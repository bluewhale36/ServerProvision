#!/usr/bin/env python3
"""S25-1 배포 전환: BIOS 자료 폴더의 메뉴 XML 을 넘긴 펌웨어마다 넣고 그 펌웨어를 승인으로 넘기는 SQL 을 만든다.

DB 에 접속하지 않는다. 자료 폴더만 읽고 SQL 을 표준 출력으로 낸다. 적용은 사람이 한다.
ddl/S25-1_bios_fw_approval.sql 을 적용한 다음에 한 번만 쓴다. 절차는 docs/deploy/pending/S25.md 에 있다.

    python3 scripts/deploy/s25-1-bios-materials.py --materials-dir /var/lib/serverprovision/internal/bios-materials \\
        --approve-with-folder-registry MS03-CE0 > /tmp/s25-1-materials.sql
    sudo mariadb server_provision < /tmp/s25-1-materials.sql

하는 일
  1. --approve-with-folder-registry 로 지정한 메인보드: 휴지통이 아닌 펌웨어마다, 속성 JSON 이 없으면
     폴더의 BiosAttributeRegistry_<메인보드>.json 을 넣는다.
  2. 폴더에 SetupData_<메인보드>.xml 이 있는 메인보드: 속성 JSON 이 이어진 펌웨어마다, 메뉴 XML 이 없으면 그 파일을 넣는다.
  3. 넘긴 자료(TRANSFERRED) 두 가지를 모두 가진, 휴지통이 아닌 펌웨어 가운데 승인 상태를 바꾼 적이 없는 것을 승인으로 넘긴다.

항목 수는 앱의 파서와 같은 규칙으로 센다. 속성 수는 RegistryEntries.Attributes 의 서로 다른 AttributeName 수,
페이지 수는 문서 전체의 Page 요소 수다(PageID 가 겹치면 앱 파서가 거절하므로 여기서도 멈춘다).
"""
import argparse
import hashlib
import json
import os
import re
import sys
import xml.etree.ElementTree as ET

BOARD_NAME = re.compile(r'^[A-Za-z0-9._-]+$')
TRANSFERRED_BY = '배포 이관'


def fail(message):
    sys.stderr.write('오류: ' + message + '\n')
    sys.exit(1)


def decode_setup_data(raw):
    """앱 파서와 같이 BOM 으로 문자 집합을 고른다. XML 선언의 encoding 은 믿지 않는다."""
    if raw[:2] == b'\xff\xfe':
        return raw[2:].decode('utf-16-le')
    if raw[:2] == b'\xfe\xff':
        return raw[2:].decode('utf-16-be')
    if raw[:3] == b'\xef\xbb\xbf':
        return raw[3:].decode('utf-8')
    return raw.decode('utf-8')


def page_count(path, raw):
    text = re.sub(r'^\s*<\?xml[^>]*\?>', '', decode_setup_data(raw), count=1)
    try:
        root = ET.fromstring(text)
    except ET.ParseError as error:
        fail('%s 를 XML 로 읽지 못했습니다: %s' % (path, error))
    if root.tag != 'SetupData':
        fail('%s 는 메뉴 XML(SetupData)이 아닙니다.' % path)
    ids = [page.get('PageID') for page in root.iter('Page')]
    if not ids or any(not page_id for page_id in ids):
        fail('%s 에 PageID 가 있는 Page 가 없습니다.' % path)
    if len(set(ids)) != len(ids):
        fail('%s 에 겹치는 PageID 가 있습니다. 앱이 이 파일을 열지 못합니다.' % path)
    return len(ids)


def attribute_count(path, raw):
    text = raw.decode('utf-8-sig')
    try:
        attributes = json.loads(text)['RegistryEntries']['Attributes']
    except (ValueError, KeyError, TypeError) as error:
        fail('%s 는 속성 JSON 이 아닙니다: %s' % (path, error))
    names = {attribute.get('AttributeName') for attribute in attributes}
    if not names or None in names:
        fail('%s 에 AttributeName 이 없는 속성이 있습니다.' % path)
    return len(names), text


def read(path):
    if not os.path.isfile(path):
        fail('파일이 없습니다: ' + path)
    with open(path, 'rb') as handle:
        return handle.read()


def sql_text(value):
    return "'" + value.replace("\\", "\\\\").replace("'", "''") + "'"


def registry_insert(board, file_name, raw):
    count, text = attribute_count(file_name, raw)
    body = text.encode('utf-8').hex()
    return count, """-- 속성 JSON: {board} 의 휴지통이 아닌 펌웨어 가운데 속성 JSON 이 없는 것 ({file}, 속성 {count}개)
INSERT INTO `bios_registry_snapshot`
       (`board_bios_id`, `bios_version`, `origin`, `captured_at`, `attribute_count`, `registry_json`, `created_at`, `updated_at`)
SELECT b.`id`, b.`version`, 'TRANSFERRED', NOW(6), {count}, CONVERT(0x{body} USING utf8mb4), NOW(6), NOW(6)
  FROM `board_bios` b JOIN `board_model` m ON m.`id` = b.`board_model_id`
 WHERE m.`model_name` = {board_sql} AND b.`is_deleted` = 0
   AND NOT EXISTS (SELECT 1 FROM `bios_registry_snapshot` r WHERE r.`board_bios_id` = b.`id`);
""".format(board=board, file=os.path.basename(file_name), count=count, body=body, board_sql=sql_text(board))


def setup_data_insert(board, file_name, raw):
    count = page_count(file_name, raw)
    return count, """-- 메뉴 XML: {board} 의 펌웨어 가운데 속성 JSON 이 있고 메뉴 XML 이 없는 것 ({file}, 페이지 {count}개)
INSERT INTO `bios_setup_data_snapshot`
       (`board_bios_id`, `bios_version`, `origin`, `captured_at`, `file_name`, `page_count`, `content_sha256`, `content`, `created_at`, `updated_at`)
SELECT b.`id`, b.`version`, 'TRANSFERRED', NOW(6), {file_sql}, {count}, '{sha}', 0x{body}, NOW(6), NOW(6)
  FROM `board_bios` b JOIN `board_model` m ON m.`id` = b.`board_model_id`
 WHERE m.`model_name` = {board_sql}
   AND EXISTS (SELECT 1 FROM `bios_registry_snapshot` r WHERE r.`board_bios_id` = b.`id`)
   AND NOT EXISTS (SELECT 1 FROM `bios_setup_data_snapshot` x WHERE x.`board_bios_id` = b.`id`);
""".format(board=board, file=os.path.basename(file_name), file_sql=sql_text(os.path.basename(file_name)), count=count,
           sha=hashlib.sha256(raw).hexdigest(), body=raw.hex(), board_sql=sql_text(board))


APPROVE = """-- 승인: 넘긴 자료 두 가지를 모두 가진, 휴지통이 아닌 펌웨어. 승인 상태를 바꾼 적이 있는 펌웨어는 건드리지 않는다.
UPDATE `board_bios` b
   SET b.`approval_status` = 'APPROVED', b.`approval_changed_at` = NOW(6), b.`approval_changed_by` = {by}
 WHERE b.`is_deleted` = 0 AND b.`approval_status` = 'UNVERIFIED' AND b.`approval_changed_at` IS NULL
   AND EXISTS (SELECT 1 FROM `bios_registry_snapshot` r WHERE r.`board_bios_id` = b.`id` AND r.`origin` = 'TRANSFERRED')
   AND EXISTS (SELECT 1 FROM `bios_setup_data_snapshot` x WHERE x.`board_bios_id` = b.`id` AND x.`origin` = 'TRANSFERRED');
""".format(by=sql_text(TRANSFERRED_BY))

REPORT = """-- 결과: 펌웨어마다 승인 상태와 자료의 출처
SELECT m.`model_name` AS 메인보드, b.`version` AS 버전, b.`version_rank` AS 순위,
       b.`is_deleted` + 0 AS 휴지통, b.`is_enabled` + 0 AS 활성, b.`approval_status` AS 승인상태,
       IFNULL(r.`origin`, '-') AS 속성JSON, IFNULL(x.`origin`, '-') AS 메뉴XML
  FROM `board_bios` b
  JOIN `board_model` m ON m.`id` = b.`board_model_id`
  LEFT JOIN `bios_registry_snapshot` r ON r.`board_bios_id` = b.`id`
  LEFT JOIN `bios_setup_data_snapshot` x ON x.`board_bios_id` = b.`id`
 ORDER BY m.`model_name`, b.`version_rank`;
"""


def main():
    parser = argparse.ArgumentParser(description='S25-1 배포 전환 SQL 을 만든다(DB 에 접속하지 않는다).')
    parser.add_argument('--materials-dir', required=True, help='BiosAttributeRegistry_*.json, SetupData_*.xml 이 있는 폴더')
    parser.add_argument('--approve-with-folder-registry', action='append', default=[], metavar='메인보드',
                        help='DB 에 속성 JSON 이 없는 메인보드. 폴더의 속성 JSON 과 메뉴 XML 을 넣고 승인으로 넘긴다')
    args = parser.parse_args()

    directory = args.materials_dir
    if not os.path.isdir(directory):
        fail('폴더가 없습니다: ' + directory)
    for board in args.approve_with_folder_registry:
        if not BOARD_NAME.match(board):
            fail('메인보드 이름에 쓸 수 없는 글자가 있습니다: ' + board)

    statements, summary = [], []
    for board in args.approve_with_folder_registry:
        path = os.path.join(directory, 'BiosAttributeRegistry_%s.json' % board)
        count, statement = registry_insert(board, path, read(path))
        statements.append(statement)
        summary.append('속성 JSON  %-12s 속성 %d개 (폴더 파일)' % (board, count))
        if not os.path.isfile(os.path.join(directory, 'SetupData_%s.xml' % board)):
            fail('%s 의 메뉴 XML 파일이 폴더에 없습니다. 속성 JSON 만 넣으면 승인되지 않습니다.' % board)

    for name in sorted(os.listdir(directory)):
        match = re.match(r'^SetupData_(.+)\.xml$', name)
        if not match:
            continue
        board = match.group(1)
        if not BOARD_NAME.match(board):
            fail('파일 이름의 메인보드 이름에 쓸 수 없는 글자가 있습니다: ' + name)
        path = os.path.join(directory, name)
        count, statement = setup_data_insert(board, path, read(path))
        statements.append(statement)
        summary.append('메뉴 XML   %-12s 페이지 %d개' % (board, count))
    if not statements:
        fail('폴더에 SetupData_*.xml 이 없습니다: ' + directory)

    out = sys.stdout
    out.write('-- S25-1 배포 전환. scripts/deploy/s25-1-bios-materials.py 가 만들었다. 한 번만 적용한다.\n')
    out.write('-- 앞서 ddl/S25-1_bios_fw_approval.sql 을 적용해야 한다.\n\n')
    out.write('START TRANSACTION;\n\n')
    out.write('\n'.join(statements))
    out.write('\n' + APPROVE)
    out.write('\nCOMMIT;\n\n')
    out.write(REPORT)
    sys.stderr.write('\n'.join(summary) + '\n')


if __name__ == '__main__':
    main()
