package com.example.serverprovision.execution.engine.ubuntu;

import com.example.serverprovision.execution.installtree.enums.InstallMediaLayout;

/**
 * Ubuntu 설치 체인 iPXE 스크립트(E4-1-c-4). 토큰 트리 URL 아래의 casper 커널 · initrd 를 받아 부팅하고, 설치 프로그램이 {@code url=} 의
 * ISO 를 RAM 디스크로 받아 {@code ds=nocloud-net;s=} 의 seed 로 무인 설치한다(공식 netboot 문서 + autoinstall 빠른 시작의 인자).
 * 각 줄이 실패하면 잠시 쉬고 /boot 로 돌아간다(RHEL · Windows 체인과 같은 폴백). iPXE 의 {@code ;} 처리는 실기 확인(T3)이다.
 */
public final class UbuntuInstallChainload {

    private UbuntuInstallChainload() {
    }

    /**
     * @param treeUrl 작업 트리 URL(토큰 경로)
     * @param isoUrl  ISO URL(토큰 경로, {@code .iso} 로 끝난다)
     * @param seedUrl NoCloud seed URL(토큰 경로, {@code /} 로 끝난다)
     * @param osLabel 콘솔에 보일 OS 이름(예 "Ubuntu 24.04.1")
     */
    public static String script(String treeUrl, String isoUrl, String seedUrl, String osLabel, long isoId, String reentryUrl) {
        InstallMediaLayout layout = InstallMediaLayout.UBUNTU_LIVE_SERVER;
        return """
                #!ipxe
                echo [provision] ubuntu install: %s (iso %d)
                echo [provision] this server: ip=${ip} mac=${mac} uuid=${uuid}
                kernel %s/%s initrd=initrd ip=dhcp url=%s autoinstall ds=nocloud-net;s=%s root=/dev/ram0 ramdisk_size=1500000 cloud-config-url=/dev/null || goto failed
                initrd %s/%s || goto failed
                boot || goto failed
                :failed
                echo [provision] ubuntu install chain failed. retrying...
                sleep 30
                chain %s
                """.formatted(osLabel, isoId, treeUrl, layout.kernel(), isoUrl, seedUrl, treeUrl, layout.initrd(), reentryUrl);
    }
}
