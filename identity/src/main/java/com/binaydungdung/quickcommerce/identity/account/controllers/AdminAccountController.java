package com.binaydungdung.quickcommerce.identity.account.controllers;

import com.binaydungdung.quickcommerce.identity.account.dtos.AccountResponse;
import com.binaydungdung.quickcommerce.identity.account.dtos.RoleChangeResponse;
import com.binaydungdung.quickcommerce.identity.api.account.AccountDeletionService;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.identity.api.account.AccountService;
import com.binaydungdung.quickcommerce.identity.api.account.ChangeRoleCommand;
import com.binaydungdung.quickcommerce.identity.api.account.Role;
import com.binaydungdung.quickcommerce.identity.api.account.RoleChangeFailure;
import com.binaydungdung.quickcommerce.shared.web.ApiDocs;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.List;
import java.util.UUID;

/**
 * Only platform admins reach these endpoints; the server's security rules check the role for every admin path. Giving
 * and taking a role are PUT and DELETE on the role, so sending the same request twice changes nothing the second time.
 */
@RestController
@RequestMapping("/api/v1/admin/accounts")
@Tag(name = "Account admin")
public class AdminAccountController {

    static final int ROLE_HISTORY_LIMIT = 100;

    private final AccountService accountService;
    private final AccountDeletionService accountDeletionService;

    public AdminAccountController(AccountService accountService, AccountDeletionService accountDeletionService) {
        this.accountService = accountService;
        this.accountDeletionService = accountDeletionService;
    }

    @GetMapping
    @Operation(summary = "Find an account by email")
    @ApiResponse(responseCode = "200", description = "The account")
    @ApiResponse(responseCode = "403", description = "The caller is not a platform admin", content = @Content)
    @ApiResponse(responseCode = "404", description = "ACCOUNT_NOT_FOUND",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> findByEmail(@RequestParam String email) {
        return accountService.findAccountByEmail(email)
                .<ResponseEntity<?>>map(account -> noStore(AccountResponse.of(account)))
                .orElseGet(AdminAccountController::accountNotFound);
    }

    @GetMapping("/{accountId}")
    @Operation(summary = "Get an account")
    @ApiResponse(responseCode = "200", description = "The account")
    @ApiResponse(responseCode = "403", description = "The caller is not a platform admin", content = @Content)
    @ApiResponse(responseCode = "404", description = "ACCOUNT_NOT_FOUND",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> getAccount(@PathVariable UUID accountId) {
        return accountService.findAccount(new AccountId(accountId))
                .<ResponseEntity<?>>map(account -> noStore(AccountResponse.of(account)))
                .orElseGet(AdminAccountController::accountNotFound);
    }

    @PutMapping("/{accountId}/roles/{role}")
    @Operation(summary = "Give a role to an account",
        description = "The role shows in the account's next access token, at the latest when the app refreshes. "
            + "Giving a role the account has changes nothing.")
    @ApiResponse(responseCode = "200", description = "The account after the change")
    @ApiResponse(responseCode = "400", description = "BAD_REQUEST: no such role", content = @Content(
        mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "403", description = "The caller is not a platform admin", content = @Content)
    @ApiResponse(responseCode = "404", description = "ACCOUNT_NOT_FOUND",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> grantRole(Principal principal, @PathVariable UUID accountId, @PathVariable Role role) {
        return accountService.grantRole(new ChangeRoleCommand(new AccountId(accountId), role, caller(principal)))
                .fold(account -> noStore(AccountResponse.of(account)), AdminAccountController::problem);
    }

    @DeleteMapping("/{accountId}/roles/{role}")
    @Operation(summary = "Take a role from an account",
        description = "Ends every session of the account, so it has to log in again and its new tokens lack the "
            + "role. Taking STORE_OPERATOR also takes every store the account was running. Taking a role the "
            + "account does not have changes nothing.")
    @ApiResponse(responseCode = "200", description = "The account after the change")
    @ApiResponse(responseCode = "400", description = "BAD_REQUEST: no such role", content = @Content(
        mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "403", description = "The caller is not a platform admin", content = @Content)
    @ApiResponse(responseCode = "404", description = "ACCOUNT_NOT_FOUND",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "409", description = "CANNOT_REVOKE_OWN_ADMIN_ROLE",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> revokeRole(Principal principal, @PathVariable UUID accountId, @PathVariable Role role) {
        return accountService.revokeRole(new ChangeRoleCommand(new AccountId(accountId), role, caller(principal)))
                .fold(account -> noStore(AccountResponse.of(account)), AdminAccountController::problem);
    }

    @DeleteMapping("/{accountId}")
    @Operation(summary = "Delete an account",
        description = """
            For a deletion request that reached support. Works like the account deleting itself, without the fresh \
            login. Deleting an account that is already deleted changes nothing. Cannot be undone.""")
    @ApiResponse(responseCode = "200", description = "The account after deletion: no email, number or roles")
    @ApiResponse(responseCode = "403", description = "The caller is not a platform admin", content = @Content)
    @ApiResponse(responseCode = "404", description = "ACCOUNT_NOT_FOUND",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "409", description = """
        ACCOUNT_HAS_OPEN_ORDERS, RIDER_ON_DELIVERY, or CANNOT_DELETE_PLATFORM_ADMIN: take the role away first""",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> deleteAccount(Principal principal, @PathVariable UUID accountId) {
        return accountDeletionService.deleteAccount(new AccountId(accountId), caller(principal))
                .fold(account -> noStore(AccountResponse.of(account)), AccountDeletionProblems::of);
    }

    @GetMapping("/{accountId}/role-changes")
    @Operation(summary = "List the roles given to and taken from an account",
        description = "Newest first, the latest " + ROLE_HISTORY_LIMIT + " changes.")
    @ApiResponse(responseCode = "200", description = "The changes; empty for an unknown account")
    @ApiResponse(responseCode = "403", description = "The caller is not a platform admin", content = @Content)
    public ResponseEntity<List<RoleChangeResponse>> listRoleChanges(@PathVariable UUID accountId) {
        return noStore(accountService.listRoleChanges(new AccountId(accountId), ROLE_HISTORY_LIMIT).stream()
                .map(RoleChangeResponse::of)
                .toList());
    }

    private static AccountId caller(Principal principal) {
        return new AccountId(UUID.fromString(principal.getName()));
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    private static ResponseEntity<?> problem(RoleChangeFailure failure) {
        if (failure instanceof RoleChangeFailure.AccountNotFound) {
            return accountNotFound();
        }
        if (failure instanceof RoleChangeFailure.CannotRevokeOwnAdminRole) {
            return problem(HttpStatus.CONFLICT, "CANNOT_REVOKE_OWN_ADMIN_ROLE",
                    "A platform admin cannot take PLATFORM_ADMIN from themselves; ask another platform admin");
        }
        throw new IllegalStateException("No response defined for " + failure.getClass().getName());
    }

    private static ResponseEntity<ProblemDetail> accountNotFound() {
        return problem(HttpStatus.NOT_FOUND, "ACCOUNT_NOT_FOUND", "There is no account with this id or email");
    }

    private static ResponseEntity<ProblemDetail> problem(HttpStatus status, String code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", code);
        return ResponseEntity.status(status).body(problem);
    }
}
