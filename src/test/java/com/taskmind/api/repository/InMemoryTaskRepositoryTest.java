package com.taskmind.api.repository;

/** Roda o contrato de {@link TaskRepository} contra a implementação em memória. */
class InMemoryTaskRepositoryTest extends TaskRepositoryContractTest {

    @Override
    protected TaskRepository newRepository() {
        return new InMemoryTaskRepository();
    }
}
