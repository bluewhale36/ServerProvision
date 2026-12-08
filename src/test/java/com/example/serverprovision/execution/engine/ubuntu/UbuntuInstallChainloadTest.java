package com.example.serverprovision.execution.engine.ubuntu;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** E4-1-c-4 — casper 체인 스크립트의 커널 인자(공식 netboot 문서 + autoinstall 빠른 시작)와 실패 폴백. */
class UbuntuInstallChainloadTest {

    @Test
    @DisplayName("커널 · initrd 는 트리 아래 casper 경로, 인자는 ip=dhcp · url=ISO · autoinstall · ds=nocloud-net;s=seed · RAM 디스크")
    void kernelArguments() {
        String script = UbuntuInstallChainload.script("http://h/t/tree", "http://h/t/install.iso", "http://h/t/seed/",
                "Ubuntu 24.04.1", 31L, "http://h/boot");
        assertThat(script).startsWith("#!ipxe\n")
                .contains("kernel http://h/t/tree/casper/vmlinuz initrd=initrd ip=dhcp url=http://h/t/install.iso autoinstall"
                        + " ds=nocloud-net;s=http://h/t/seed/ root=/dev/ram0 ramdisk_size=1500000 cloud-config-url=/dev/null || goto failed")
                .contains("initrd http://h/t/tree/casper/initrd || goto failed")
                .contains("chain http://h/boot");
    }
}
