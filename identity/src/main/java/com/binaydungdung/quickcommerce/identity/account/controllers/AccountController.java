package com.binaydungdung.quickcommerce.identity.account.controllers;

import com.binaydungdung.quickcommerce.identity.account.dtos.MyAccountResponse;
import com.binaydungdung.quickcommerce.identity.api.account.AccountDeletionService;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.identity.api.account.AccountService;
import com.binaydungdung.quickcommerce.identity.api.login.SessionId;
import com.binaydungdung.quickcommerce.identity.token.services.AccessTokenClaims;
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
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.UUID;

/** For any signed-in account, whatever its roles. */
@RestController
@Tag(name = "Accounts")
public class AccountController {

    public static final String ME_PATH = "/api/v1/accounts/me";

    private final AccountService accountService;
    private final AccountDeletionService accountDeletionService;

    public AccountController(AccountService accountService, AccountDeletionService accountDeletionService) {
        this.accountService = accountService;
        this.accountDeletionService = accountDeletionService;
    }

    @GetMapping(ME_PATH)
    @Operation(summary = "Get the signed-in account",
        description = "Read from the database, so roles given or taken since the access token was issued show here "
            + "at once.")
    @ApiResponse(responseCode = "200", description = "The account")
    @ApiResponse(responseCode = "404", description = "ACCOUNT_NOT_FOUND: the account was deleted after the token was "
        + "issued",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> getMyAccount(Principal principal) {
        return accountService.findAccount(new AccountId(UUID.fromString(principal.getName())))
                .<ResponseEntity<?>>map(account -> ResponseEntity.ok().cacheControl(CacheControl.noStore())
                        .body(MyAccountResponse.of(account)))
                .orElseGet(AccountController::accountNotFound);
    }

    @DeleteMapping(ME_PATH)
    @Operation(summary = "Delete the signed-in account",
        description = """
            Removes the email, mobile number, name and the delivery addresses of past orders, ends every session and \
            takes away every staff role. Past orders stay, without their address. The email gets a last message. \
            Needs a fresh login: the access token's session must have started within the last 10 minutes (set by \
            identity.account-deletion.login-within), so log in again first. Cannot be undone.""")
    @ApiResponse(responseCode = "204", description = "Deleted; every token of the account stops working")
    @ApiResponse(responseCode = "403", description = "RECENT_LOGIN_REQUIRED: log in again, then delete",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "409", description = """
        ACCOUNT_HAS_OPEN_ORDERS: wait until they are delivered or cancel them; RIDER_ON_DELIVERY: deliver the \
        order in hand first; CANNOT_DELETE_PLATFORM_ADMIN""",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> deleteMyAccount(JwtAuthenticationToken authentication) {
        Jwt token = authentication.getToken();
        AccountId accountId = new AccountId(UUID.fromString(token.getSubject()));
        SessionId sessionId = new SessionId(UUID.fromString(token.getClaimAsString(AccessTokenClaims.SESSION_ID)));
        return accountDeletionService.deleteOwnAccount(accountId, sessionId)
                .fold(deleted -> ResponseEntity.noContent().build(), AccountDeletionProblems::of);
    }

    private static ResponseEntity<ProblemDetail> accountNotFound() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "This account does not exist");
        problem.setProperty("code", "ACCOUNT_NOT_FOUND");
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(problem);
    }
}
