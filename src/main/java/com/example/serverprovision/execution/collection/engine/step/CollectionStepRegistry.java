package com.example.serverprovision.execution.collection.engine.step;

import com.example.serverprovision.execution.collection.engine.CollectionContext;
import com.example.serverprovision.execution.engine.worker.WorkerStepRegistry;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/** 수집 실행기의 행을 순서대로 세우고 처음 맞는 행을 찾는다. */
@Component
public class CollectionStepRegistry {

    private final WorkerStepRegistry<CollectionContext, CollectionStep> delegate;

    public CollectionStepRegistry(List<CollectionStep> steps) {
        this.delegate = new WorkerStepRegistry<>("collection", steps);
    }

    public Optional<CollectionStep> firstMatching(CollectionContext context) {
        return delegate.firstMatching(context);
    }
}
