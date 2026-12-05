package com.railflow.cli;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.railflow.auth.Accounts;
import com.railflow.common.ApiException;
import java.io.Console;
import java.util.Arrays;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

/** Creates one administrator-provisioned account against the configured database. */
@Component
@Profile("account-create & !web & !schema & !import")
class AccountCreateCommand implements ApplicationRunner {
    private final Accounts accounts;
    private final ObjectMapper mapper;
    private final String name;

    AccountCreateCommand(Accounts accounts, ObjectMapper mapper, @Value("${railflow.account.name:}") String name) {
        this.accounts = accounts;
        this.mapper = mapper;
        this.name = name;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            accounts.create(name, readPassword());
        } catch (ApiException rejected) {
            fail("VALIDATION_FAILED", 2);
            return;
        } catch (DuplicateKeyException duplicate) {
            fail("ACCOUNT_EXISTS", 2);
            return;
        } catch (DataAccessException unavailable) {
            fail("DATABASE_UNAVAILABLE", 4);
            return;
        } catch (RuntimeException unexpected) {
            fail("INTERNAL_ERROR", 5);
            return;
        }
        CliOutput.emit(mapper, Map.of("result", "CREATED"), 0);
    }

    private void fail(String code, int exitCode) {
        CliOutput.emit(mapper, Map.of("result", "FAILED", "errorCode", code), exitCode);
    }

    private static String readPassword() {
        String supplied = System.getenv("RAILFLOW_ACCOUNT_PASSWORD");
        if (supplied != null) return supplied;
        Console console = System.console();
        if (console == null) return null;
        char[] password = console.readPassword("Account password: ");
        if (password == null) return null;
        try {
            return new String(password);
        } finally {
            Arrays.fill(password, '\0');
        }
    }
}
