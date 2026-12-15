package com.taskmind.api.tenancy;

/** O que se pode fazer numa organização. Cada {@link OrganizationRole} concede um conjunto destas. */
public enum Permission {
    /** Ler tarefas, filas, dependências e histórico. */
    TASK_READ,
    /** Mudar o estado de uma tarefa (inclui o entregador, que conclui entregas). */
    TASK_STATUS,
    /** Criar e editar tarefas e dependências. */
    TASK_WRITE,
    /** Excluir tarefas. */
    TASK_DELETE,
    /** Ver os membros e seus papéis. */
    MEMBER_READ,
    /** Adicionar, mudar o papel e remover membros (com os limites de {@link OrganizationRole#canAssign}). */
    MEMBER_MANAGE,
    /** Renomear e excluir a organização. */
    ORGANIZATION_MANAGE
}
