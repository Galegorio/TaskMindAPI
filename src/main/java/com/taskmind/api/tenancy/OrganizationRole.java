package com.taskmind.api.tenancy;

import java.util.EnumSet;
import java.util.Set;

/**
 * Papel de um usuário numa organização, do mais ao menos poderoso. O papel de plataforma (administrador de todas as
 * organizações) não está aqui: vem do token, não de um vínculo (veja {@code CurrentUser#platformAdmin}).
 */
public enum OrganizationRole {
    /** Dono: tudo, inclusive excluir a organização e nomear outros donos. */
    OWNER(EnumSet.allOf(Permission.class)),
    /** Administrador: tudo, menos excluir a organização e mexer em donos e administradores. */
    ADMIN(EnumSet.of(Permission.TASK_READ, Permission.TASK_STATUS, Permission.TASK_WRITE, Permission.TASK_DELETE,
            Permission.MEMBER_READ, Permission.MEMBER_MANAGE)),
    /** Gerente: cuida das tarefas, inclusive excluí-las, e vê a equipe. */
    MANAGER(EnumSet.of(Permission.TASK_READ, Permission.TASK_STATUS, Permission.TASK_WRITE, Permission.TASK_DELETE,
            Permission.MEMBER_READ)),
    /** Membro: cria e edita tarefas; não exclui. */
    MEMBER(EnumSet.of(Permission.TASK_READ, Permission.TASK_STATUS, Permission.TASK_WRITE)),
    /** Entregador: lê as tarefas e muda o estado delas. */
    COURIER(EnumSet.of(Permission.TASK_READ, Permission.TASK_STATUS)),
    /** Leitor: só lê. */
    VIEWER(EnumSet.of(Permission.TASK_READ));

    private final Set<Permission> permissions;

    OrganizationRole(Set<Permission> permissions) {
        this.permissions = Set.copyOf(permissions);
    }

    public boolean allows(Permission permission) {
        return permissions.contains(permission);
    }

    /**
     * Se quem tem este papel pode dar {@code target} a alguém, ou mexer em quem já o tem. Dono mexe em todos;
     * administrador, só nos papéis abaixo do seu; os demais, em ninguém.
     */
    public boolean canAssign(OrganizationRole target) {
        if (this == OWNER) {
            return true;
        }
        return allows(Permission.MEMBER_MANAGE) && target.compareTo(this) > 0;
    }
}
