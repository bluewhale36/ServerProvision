package com.example.serverprovision.execution.collection.engine.step;

import com.example.serverprovision.execution.collection.engine.CollectionContext;
import com.example.serverprovision.execution.engine.worker.WorkerStep;

/** 수집 실행기의 행 하나. 주기마다 처음 맞는 행 하나만 실행된다. */
public interface CollectionStep extends WorkerStep<CollectionContext> {
}
