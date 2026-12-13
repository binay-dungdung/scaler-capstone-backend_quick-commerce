package com.binaydungdung.quickcommerce.identity.account.controllers;

import com.binaydungdung.quickcommerce.identity.account.dtos.MyAccountResponse;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.identity.api.account.AccountService;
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

    public AccountController(AccountService accountService) {
        this.accountService = accountService;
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

    private static ResponseEntity<ProblemDetail> accountNotFound() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "This account does not exist");
        problem.setProperty("code", "ACCOUNT_NOT_FOUND");
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(problem);
    }
}
