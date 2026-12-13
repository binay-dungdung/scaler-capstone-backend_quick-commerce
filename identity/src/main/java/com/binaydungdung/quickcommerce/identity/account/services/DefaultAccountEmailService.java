package com.binaydungdung.quickcommerce.identity.account.services;

import com.binaydungdung.quickcommerce.identity.account.models.Account;
import com.binaydungdung.quickcommerce.identity.account.repositories.AccountRepository;
import com.binaydungdung.quickcommerce.identity.api.account.AccountEmailService;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.notification.api.EmailMessage;
import com.binaydungdung.quickcommerce.notification.api.EmailOutbox;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Reads the address when the email is queued, so an email changed since the order was placed is used. */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class DefaultAccountEmailService implements AccountEmailService {

    private static final Logger log = LoggerFactory.getLogger(DefaultAccountEmailService.class);

    private final AccountRepository accounts;
    private final EmailOutbox emailOutbox;

    public DefaultAccountEmailService(AccountRepository accounts, EmailOutbox emailOutbox) {
        this.accounts = accounts;
        this.emailOutbox = emailOutbox;
    }

    @Override
    public boolean emailAccount(AccountId accountId, String subject, String body) {
        Account account = accounts.findById(accountId.value()).orElse(null);
        if (account == null) {
            log.warn("No account {} to email about: {}", accountId.value(), subject);
            return false;
        }
        if (!account.hasEmail()) {
            log.debug("Account {} has no email, so this was not emailed: {}", accountId.value(), subject);
            return false;
        }
        emailOutbox.add(new EmailMessage(account.getEmail(), subject,
                "Hi " + account.getDisplayName() + ",\n\n" + body));
        return true;
    }
}
