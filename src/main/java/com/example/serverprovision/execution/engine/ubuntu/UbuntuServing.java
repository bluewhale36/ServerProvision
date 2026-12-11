package com.example.serverprovision.execution.engine.ubuntu;

import com.example.serverprovision.execution.engine.osinstall.InstallDisk;
import com.example.serverprovision.execution.engine.osinstall.InstallMedia;
import com.example.serverprovision.execution.engine.osinstall.TreeServing;
import com.example.serverprovision.execution.engine.ubuntu.autoinstall.AutoinstallDocument;
import com.example.serverprovision.execution.installtree.vo.InstallTree;

import java.util.Objects;

/**
 * Ubuntu 서빙 토큰 하나가 가리키는 내용(E4-1-c-1, seed 는 E4-1-c-4). seed(user-data · meta-data)는 토큰을 발급할 때 한 번 렌더해
 * 여기 둔다. 설치 프로그램이 몇 번을 요청해도 같은 내용이 나간다. 트리는 커널 · initrd 를, 트리의 원본은 ISO 서빙을 맡는다.
 */
public record UbuntuServing(AutoinstallDocument seed, InstallTree tree, InstallMedia media, InstallDisk disk) implements TreeServing {

    public UbuntuServing {
        Objects.requireNonNull(seed, "seed");
        Objects.requireNonNull(tree, "tree");
        Objects.requireNonNull(media, "media");
        Objects.requireNonNull(disk, "disk");
    }
}
