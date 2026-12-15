package com.taskmind.api.tenancy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Escopo de organização e a matriz de papéis, sem banco. */
class TenancyUnitTest {

    @Test
    void foraDeEscopoFalhaFechado() {
        assertThrows(IllegalStateException.class, TenantContext::require);
        assertThrows(IllegalStateException.class, TenantContext::organization);
    }

    @Test
    void escoposSeAninhamERestauramOAnterior() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        try (TenantContext.Scope fora = TenantContext.open(a, "alice")) {
            try (TenantContext.Scope dentro = TenantContext.open(b, null)) {
                assertEquals(b, TenantContext.organization());
                assertNull(TenantContext.require().actor());
                dentro.close(); // fechar duas vezes não desfaz o escopo de fora
            }
            assertEquals(a, TenantContext.organization());
            assertEquals("alice", TenantContext.require().actor());
        }
        assertThrows(IllegalStateException.class, TenantContext::require);
        assertThrows(NullPointerException.class, () -> new TenantContext.Current(null, "x"));
    }

    @Test
    void papeisConcedemPermissoesEmOrdem() {
        for (Permission p : Permission.values()) {
            assertTrue(OrganizationRole.OWNER.allows(p));
        }
        assertFalse(OrganizationRole.ADMIN.allows(Permission.ORGANIZATION_MANAGE));
        assertTrue(OrganizationRole.MANAGER.allows(Permission.TASK_DELETE));
        assertFalse(OrganizationRole.MEMBER.allows(Permission.TASK_DELETE));
        assertTrue(OrganizationRole.COURIER.allows(Permission.TASK_STATUS));
        assertFalse(OrganizationRole.COURIER.allows(Permission.TASK_WRITE));
        assertFalse(OrganizationRole.VIEWER.allows(Permission.TASK_STATUS));
    }

    @Test
    void soQuemGerenciaMembrosAtribuiPapeisAbaixoDoSeu() {
        for (OrganizationRole r : OrganizationRole.values()) {
            assertTrue(OrganizationRole.OWNER.canAssign(r));
            assertFalse(OrganizationRole.MANAGER.canAssign(r));
            assertFalse(OrganizationRole.VIEWER.canAssign(r));
        }
        assertFalse(OrganizationRole.ADMIN.canAssign(OrganizationRole.OWNER));
        assertFalse(OrganizationRole.ADMIN.canAssign(OrganizationRole.ADMIN));
        assertTrue(OrganizationRole.ADMIN.canAssign(OrganizationRole.MANAGER));
        assertTrue(OrganizationRole.ADMIN.canAssign(OrganizationRole.VIEWER));
    }
}
