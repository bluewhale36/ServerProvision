package com.example.serverprovision.provisioning.biossetting.repository;

/** 속성 JSON 행의 요약. 속성 수를 더 든다. */
public interface BiosRegistrySummary extends BiosMaterialSummary {

    int getAttributeCount();
}
