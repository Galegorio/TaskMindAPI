package com.taskmind.api.web;

import com.taskmind.api.security.CurrentUser;
import com.taskmind.api.tenancy.OrganizationRole;
import com.taskmind.api.tenancy.OrganizationService;
import com.taskmind.api.tenancy.OrganizationService.Access;
import com.taskmind.api.tenancy.OrganizationService.MembershipChange;
import com.taskmind.api.tenancy.OrganizationService.Organization;
import com.taskmind.api.tenancy.Permission;
import com.taskmind.api.web.V1Dto.CreateOrganizationRequest;
import com.taskmind.api.web.V1Dto.MeResponse;
import com.taskmind.api.web.V1Dto.MemberRequest;
import com.taskmind.api.web.V1Dto.MemberResponse;
import com.taskmind.api.web.V1Dto.OrganizationResponse;
import com.taskmind.api.web.V1Dto.PageResponse;
import com.taskmind.api.web.V1Dto.Paging;
import com.taskmind.api.web.V1Dto.RenameOrganizationRequest;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** {@code /api/v1}: o usuário autenticado, organizações e membros. Toda rota exige token (401 sem ele). */
@Tag(name = "v1 - Organizações", description = "Organizações, membros e papéis")
@SecurityRequirement(name = "bearer")
@RestController
@RequestMapping("/api/v1")
@Validated
public class OrganizationV1Controller {

    private final OrganizationService organizations;

    public OrganizationV1Controller(OrganizationService organizations) {
        this.organizations = organizations;
    }

    /** Quem é o usuário do token. */
    @GetMapping("/me")
    public MeResponse me(CurrentUser user) {
        return new MeResponse(user.subject(), user.platformAdmin());
    }

    /** Organizações de que o usuário participa, com o papel dele em cada uma. */
    @GetMapping("/organizations")
    public PageResponse<OrganizationResponse> list(CurrentUser user,
            @RequestParam(name = "page", required = false) Integer page,
            @RequestParam(name = "size", required = false) Integer size) {
        Paging paging = Paging.of(page, size);
        OrganizationService.Page<OrganizationService.OrganizationWithRole> result =
                organizations.listMine(user, paging.offset(), paging.size());
        return new PageResponse<>(result.items().stream()
                .map(o -> OrganizationResponse.from(o.organization(), o.role())).toList(),
                paging.page(), paging.size(), result.total());
    }

    /** Cria a organização; quem cria vira OWNER. Slug repetido: 409. */
    @PostMapping("/organizations")
    @ResponseStatus(HttpStatus.CREATED)
    public OrganizationResponse create(CurrentUser user, @Valid @RequestBody CreateOrganizationRequest request) {
        Organization org = organizations.create(user, request.slug(), request.name());
        return OrganizationResponse.from(org, OrganizationRole.OWNER);
    }

    @GetMapping("/organizations/{org}")
    public OrganizationResponse get(CurrentUser user, @PathVariable("org") UUID org) {
        Access access = organizations.authorize(user, org, Permission.TASK_READ);
        return OrganizationResponse.from(access.organization(), access.role());
    }

    /** Renomeia (só OWNER). */
    @PatchMapping("/organizations/{org}")
    public OrganizationResponse rename(CurrentUser user, @PathVariable("org") UUID org,
            @Valid @RequestBody RenameOrganizationRequest request) {
        Organization renamed = organizations.rename(user, org, request.name());
        return OrganizationResponse.from(renamed, organizations.authorize(user, org, Permission.TASK_READ).role());
    }

    /** Exclui (só OWNER), se não tiver mais tarefas. */
    @DeleteMapping("/organizations/{org}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(CurrentUser user, @PathVariable("org") UUID org) {
        organizations.delete(user, org);
    }

    /** Membros (MANAGER ou acima). */
    @GetMapping("/organizations/{org}/members")
    public PageResponse<MemberResponse> members(CurrentUser user, @PathVariable("org") UUID org,
            @RequestParam(name = "page", required = false) Integer page,
            @RequestParam(name = "size", required = false) Integer size) {
        Paging paging = Paging.of(page, size);
        OrganizationService.Page<OrganizationService.Membership> result =
                organizations.members(user, org, paging.offset(), paging.size());
        return new PageResponse<>(result.items().stream().map(MemberResponse::from).toList(), paging.page(),
                paging.size(), result.total());
    }

    /**
     * Adiciona o membro (201) ou muda o papel dele (200). {@code subject} é o {@code sub} do usuário no provedor de
     * identidade. ADMIN ou OWNER; só OWNER mexe em OWNER e ADMIN.
     */
    @PutMapping("/organizations/{org}/members/{subject}")
    public ResponseEntity<MemberResponse> putMember(CurrentUser user, @PathVariable("org") UUID org,
            @PathVariable("subject") @Size(min = 1, max = CurrentUser.MAX_SUBJECT_LENGTH) String subject,
            @Valid @RequestBody MemberRequest request) {
        MembershipChange change = organizations.putMember(user, org, subject, request.role());
        return ResponseEntity.status(change.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(MemberResponse.from(change.membership()));
    }

    /** Remove o membro. Qualquer membro pode sair; o último OWNER, não. */
    @DeleteMapping("/organizations/{org}/members/{subject}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeMember(CurrentUser user, @PathVariable("org") UUID org,
            @PathVariable("subject") @Size(min = 1, max = CurrentUser.MAX_SUBJECT_LENGTH) String subject) {
        organizations.removeMember(user, org, subject);
    }
}
