package com.taskmind.api.tenancy;

import com.taskmind.api.domain.exception.DomainException.Kind;
import com.taskmind.api.domain.exception.RuleViolationException;
import com.taskmind.api.security.CurrentUser;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Organizações, vínculos (quem participa e com que papel) e a checagem de permissão do {@code /api/v1}.
 *
 * <p>Regras:
 *
 * <ul>
 *   <li>quem não participa de uma organização recebe 404, exista ela ou não: o id não revela nada;
 *   <li>participante sem a permissão: 403. O administrador da plataforma pode tudo em todas;
 *   <li>quem cria uma organização vira o dono dela;
 *   <li>só o dono mexe em donos e administradores; o administrador, só nos papéis abaixo do seu;
 *   <li>uma organização nunca fica sem dono (rebaixar ou remover o último: 409);
 *   <li>cotas: organizações criadas por usuário e membros por organização ({@code taskmind.quotas.*}).
 * </ul>
 *
 * <p>Mudanças de membros travam a linha da organização ({@code FOR UPDATE}), para duas mudanças simultâneas não
 * deixarem a organização sem dono.
 */
@Service
@Transactional
public class OrganizationService {

    /** Organização como a API a devolve. */
    public record Organization(UUID id, String slug, String name, Instant createdAt) {
    }

    /** Vínculo de alguém com uma organização. */
    public record Membership(String subject, OrganizationRole role, Instant createdAt) {
    }

    /** Organização com o papel de quem consulta. */
    public record OrganizationWithRole(Organization organization, OrganizationRole role) {
    }

    /**
     * Acesso concedido.
     *
     * @param role papel do usuário; {@code null} para administrador da plataforma sem vínculo
     */
    public record Access(Organization organization, OrganizationRole role, boolean platformAdmin) {

        /** Se este acesso pode dar {@code target} a alguém ou mexer em quem o tem. */
        boolean canAssign(OrganizationRole target) {
            return platformAdmin || (role != null && role.canAssign(target));
        }
    }

    /** Uma página de resultados. */
    public record Page<T>(List<T> items, long total) {
        public Page {
            items = List.copyOf(items);
        }
    }

    /** Segunda metade da chave do advisory lock da cota de organizações (a primeira é o usuário). */
    private static final int ORGANIZATION_QUOTA_LOCK = 7_301_002;

    private final JdbcClient jdbc;
    private final Clock clock;
    private final int maxOrganizationsPerUser;
    private final int maxMembersPerOrganization;

    public OrganizationService(JdbcClient jdbc, Clock clock,
            @Value("${taskmind.quotas.organizations-per-user:10}") int maxOrganizationsPerUser,
            @Value("${taskmind.quotas.members-per-organization:1000}") int maxMembersPerOrganization) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.maxOrganizationsPerUser = maxOrganizationsPerUser;
        this.maxMembersPerOrganization = maxMembersPerOrganization;
    }

    // ---------- permissão ----------

    /**
     * Confere se o usuário pode fazer {@code permission} na organização.
     *
     * @throws RuleViolationException 404 {@code ORGANIZATION_NOT_FOUND} (inexistente ou sem vínculo); 403
     *                                {@code FORBIDDEN} (vínculo sem a permissão)
     */
    @Transactional(readOnly = true)
    public Access authorize(CurrentUser user, UUID organizationId, Permission permission) {
        Optional<Organization> org = find(organizationId);
        Optional<OrganizationRole> role = org.flatMap(o -> roleOf(o.id(), user.subject()));
        if (org.isPresent() && user.platformAdmin()) {
            return new Access(org.get(), role.orElse(null), true);
        }
        if (org.isEmpty() || role.isEmpty()) {
            throw organizationNotFound(organizationId);
        }
        if (!role.get().allows(permission)) {
            throw forbidden(permission);
        }
        return new Access(org.get(), role.get(), false);
    }

    // ---------- organizações ----------

    /**
     * Cria a organização; quem cria vira o dono.
     *
     * @throws RuleViolationException 409 {@code DUPLICATE_ORGANIZATION} (slug em uso); 409 {@code QUOTA_EXCEEDED}
     */
    public Organization create(CurrentUser user, String slug, String name) {
        jdbc.sql("SELECT 1 FROM pg_advisory_xact_lock(:key, hashtext(:subject))")
                .param("key", ORGANIZATION_QUOTA_LOCK).param("subject", user.subject()).query(Integer.class).single();
        long owned = jdbc.sql("SELECT count(*) FROM organizations WHERE created_by = :subject")
                .param("subject", user.subject()).query(Long.class).single();
        if (!user.platformAdmin() && owned >= maxOrganizationsPerUser) {
            throw quotaExceeded("organizações criadas por usuário", maxOrganizationsPerUser);
        }
        if (jdbc.sql("SELECT count(*) FROM organizations WHERE slug = :slug").param("slug", slug)
                .query(Long.class).single() > 0) {
            throw new RuleViolationException("DUPLICATE_ORGANIZATION", Kind.CONFLICT, "DuplicateOrganization",
                    "já existe uma organização com o slug '" + slug + "'", Map.of("slug", slug));
        }
        Organization org = new Organization(UUID.randomUUID(), slug, name.strip(), now());
        jdbc.sql("""
                        INSERT INTO organizations (id, slug, name, created_at, created_by)
                        VALUES (:id, :slug, :name, :at, :by)""")
                .param("id", org.id()).param("slug", org.slug()).param("name", org.name())
                .param("at", timestamp(org.createdAt())).param("by", user.subject()).update();
        insertMember(org.id(), user.subject(), OrganizationRole.OWNER, user.subject());
        return org;
    }

    /** Organizações de que o usuário participa, por slug. */
    @Transactional(readOnly = true)
    public Page<OrganizationWithRole> listMine(CurrentUser user, int offset, int limit) {
        List<OrganizationWithRole> items = jdbc.sql("""
                        SELECT o.id, o.slug, o.name, o.created_at, m.role
                        FROM organizations o JOIN memberships m ON m.organization_id = o.id
                        WHERE m.subject = :subject ORDER BY o.slug LIMIT :limit OFFSET :offset""")
                .param("subject", user.subject()).param("limit", limit).param("offset", offset)
                .query((rs, n) -> new OrganizationWithRole(organization(rs),
                        OrganizationRole.valueOf(rs.getString("role"))))
                .list();
        long total = jdbc.sql("SELECT count(*) FROM memberships WHERE subject = :subject")
                .param("subject", user.subject()).query(Long.class).single();
        return new Page<>(items, total);
    }

    /** Renomeia. Exige {@link Permission#ORGANIZATION_MANAGE}. */
    public Organization rename(CurrentUser user, UUID organizationId, String name) {
        Access access = authorize(user, organizationId, Permission.ORGANIZATION_MANAGE);
        jdbc.sql("UPDATE organizations SET name = :name WHERE id = :id")
                .param("name", name.strip()).param("id", organizationId).update();
        Organization org = access.organization();
        return new Organization(org.id(), org.slug(), name.strip(), org.createdAt());
    }

    /**
     * Exclui a organização, com membros e histórico. Exige {@link Permission#ORGANIZATION_MANAGE}.
     *
     * @throws RuleViolationException 409 {@code ORGANIZATION_NOT_EMPTY} (ainda tem tarefas) ou
     *                                {@code LEGACY_ORGANIZATION} (a das rotas antigas não se exclui)
     */
    public void delete(CurrentUser user, UUID organizationId) {
        authorize(user, organizationId, Permission.ORGANIZATION_MANAGE);
        if (TenantContext.LEGACY_ORGANIZATION.equals(organizationId)) {
            throw new RuleViolationException("LEGACY_ORGANIZATION", Kind.CONFLICT, "LegacyOrganization",
                    "a organização das rotas antigas não pode ser excluída");
        }
        lockOrganization(organizationId);
        // tarefas, histórico e identidades estão sob Row-Level Security: só dentro do escopo da organização
        try (TenantContext.Scope scope = TenantContext.open(organizationId, user.subject())) {
            if (jdbc.sql("SELECT count(*) FROM tasks WHERE organization_id = :id").param("id", organizationId)
                    .query(Long.class).single() > 0) {
                throw new RuleViolationException("ORGANIZATION_NOT_EMPTY", Kind.CONFLICT, "OrganizationNotEmpty",
                        "exclua as tarefas da organização antes de excluí-la");
            }
            jdbc.sql("DELETE FROM task_history WHERE organization_id = :id").param("id", organizationId).update();
            jdbc.sql("DELETE FROM task_identities WHERE organization_id = :id").param("id", organizationId)
                    .update();
        }
        jdbc.sql("DELETE FROM organizations WHERE id = :id").param("id", organizationId).update();
    }

    // ---------- membros ----------

    /** Membros da organização, por {@code subject}. Exige {@link Permission#MEMBER_READ}. */
    @Transactional(readOnly = true)
    public Page<Membership> members(CurrentUser user, UUID organizationId, int offset, int limit) {
        authorize(user, organizationId, Permission.MEMBER_READ);
        List<Membership> items = jdbc.sql("""
                        SELECT subject, role, created_at FROM memberships WHERE organization_id = :id
                        ORDER BY subject LIMIT :limit OFFSET :offset""")
                .param("id", organizationId).param("limit", limit).param("offset", offset)
                .query((rs, n) -> membership(rs))
                .list();
        return new Page<>(items, countMembers(organizationId));
    }

    /**
     * Adiciona o membro ou muda o papel dele. Exige {@link Permission#MEMBER_MANAGE} e poder sobre o papel atual e
     * o novo.
     *
     * @return o vínculo e se ele é novo
     */
    public MembershipChange putMember(CurrentUser user, UUID organizationId, String subject, OrganizationRole role) {
        Access access = authorize(user, organizationId, Permission.MEMBER_MANAGE);
        lockOrganization(organizationId);
        Optional<OrganizationRole> current = roleOf(organizationId, subject);
        if (!access.canAssign(role) || (current.isPresent() && !access.canAssign(current.get()))) {
            throw forbidden(Permission.MEMBER_MANAGE);
        }
        if (current.isEmpty()) {
            if (countMembers(organizationId) >= maxMembersPerOrganization) {
                throw quotaExceeded("membros por organização", maxMembersPerOrganization);
            }
            insertMember(organizationId, subject, role, user.subject());
        } else if (current.get() != role) {
            if (current.get() == OrganizationRole.OWNER) {
                requireAnotherOwner(organizationId);
            }
            jdbc.sql("UPDATE memberships SET role = :role WHERE organization_id = :id AND subject = :subject")
                    .param("role", role.name()).param("id", organizationId).param("subject", subject).update();
        }
        Membership membership = jdbc.sql("""
                        SELECT subject, role, created_at FROM memberships
                        WHERE organization_id = :id AND subject = :subject""")
                .param("id", organizationId).param("subject", subject)
                .query((rs, n) -> membership(rs))
                .single();
        return new MembershipChange(membership, current.isEmpty());
    }

    /** Resultado de {@link #putMember}. */
    public record MembershipChange(Membership membership, boolean created) {
    }

    /**
     * Remove o membro. Qualquer membro pode sair (remover a si mesmo); remover outro exige
     * {@link Permission#MEMBER_MANAGE} e poder sobre o papel dele.
     *
     * @throws RuleViolationException 404 {@code MEMBER_NOT_FOUND}; 409 {@code LAST_OWNER}
     */
    public void removeMember(CurrentUser user, UUID organizationId, String subject) {
        boolean self = subject.equals(user.subject());
        Access access = authorize(user, organizationId, self ? Permission.TASK_READ : Permission.MEMBER_MANAGE);
        lockOrganization(organizationId);
        OrganizationRole current = roleOf(organizationId, subject).orElseThrow(() -> new RuleViolationException(
                "MEMBER_NOT_FOUND", Kind.NOT_FOUND, "MemberNotFound", "membro não encontrado"));
        if (!self && !access.canAssign(current)) {
            throw forbidden(Permission.MEMBER_MANAGE);
        }
        if (current == OrganizationRole.OWNER) {
            requireAnotherOwner(organizationId);
        }
        jdbc.sql("DELETE FROM memberships WHERE organization_id = :id AND subject = :subject")
                .param("id", organizationId).param("subject", subject).update();
    }

    // ---------- auxiliares ----------

    private Optional<Organization> find(UUID id) {
        return jdbc.sql("SELECT id, slug, name, created_at FROM organizations WHERE id = :id").param("id", id)
                .query((rs, n) -> organization(rs)).optional();
    }

    private Optional<OrganizationRole> roleOf(UUID organizationId, String subject) {
        return jdbc.sql("SELECT role FROM memberships WHERE organization_id = :id AND subject = :subject")
                .param("id", organizationId).param("subject", subject)
                .query(String.class).optional().map(OrganizationRole::valueOf);
    }

    private long countMembers(UUID organizationId) {
        return jdbc.sql("SELECT count(*) FROM memberships WHERE organization_id = :id").param("id", organizationId)
                .query(Long.class).single();
    }

    private void insertMember(UUID organizationId, String subject, OrganizationRole role, String createdBy) {
        jdbc.sql("""
                        INSERT INTO memberships (organization_id, subject, role, created_at, created_by)
                        VALUES (:id, :subject, :role, :at, :by)""")
                .param("id", organizationId).param("subject", subject).param("role", role.name())
                .param("at", timestamp(now())).param("by", createdBy).update();
    }

    private void lockOrganization(UUID organizationId) {
        jdbc.sql("SELECT id FROM organizations WHERE id = :id FOR UPDATE").param("id", organizationId)
                .query(UUID.class).single();
    }

    private void requireAnotherOwner(UUID organizationId) {
        long owners = jdbc.sql("SELECT count(*) FROM memberships WHERE organization_id = :id AND role = 'OWNER'")
                .param("id", organizationId).query(Long.class).single();
        if (owners <= 1) {
            throw new RuleViolationException("LAST_OWNER", Kind.CONFLICT, "LastOwner",
                    "a organização ficaria sem dono: nomeie outro dono antes");
        }
    }

    private Instant now() {
        return clock.instant();
    }

    private static OffsetDateTime timestamp(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, OffsetDateTime.class).toInstant();
    }

    private static Membership membership(ResultSet rs) throws SQLException {
        return new Membership(rs.getString("subject"), OrganizationRole.valueOf(rs.getString("role")),
                instant(rs, "created_at"));
    }

    private static Organization organization(ResultSet rs) throws SQLException {
        return new Organization(rs.getObject("id", UUID.class), rs.getString("slug"), rs.getString("name"),
                instant(rs, "created_at"));
    }

    static RuleViolationException organizationNotFound(UUID organizationId) {
        return new RuleViolationException("ORGANIZATION_NOT_FOUND", Kind.NOT_FOUND, "OrganizationNotFound",
                "organização " + organizationId + " não encontrada", Map.of("organizationId", organizationId));
    }

    static RuleViolationException forbidden(Permission permission) {
        return new RuleViolationException("FORBIDDEN", Kind.FORBIDDEN, "Forbidden",
                "seu papel nesta organização não permite esta operação", Map.of("permission", permission));
    }

    private static RuleViolationException quotaExceeded(String what, int limit) {
        return new RuleViolationException("QUOTA_EXCEEDED", Kind.CONFLICT, "QuotaExceeded",
                "limite de " + what + " atingido (" + limit + ")", Map.of("limit", limit));
    }
}
