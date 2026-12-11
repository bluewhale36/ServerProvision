package com.example.serverprovision.provisioning.biossetting.repository;

/** 메뉴 XML 행의 요약. 페이지 수를 더 든다. */
public interface BiosSetupDataSummary extends BiosMaterialSummary {

    int getPageCount();
}
