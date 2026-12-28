package com.railflow.auth;

import com.railflow.auth.mapper.AccountMapper;
import com.railflow.common.ApiException;
import com.railflow.common.ErrorCode;
import com.railflow.common.Params;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

@Service
@Profile({"web", "account-create"})
public class Accounts {
    private static final Pattern PUBLIC_NAME = Pattern.compile("[A-Za-z0-9_\\-[\\p{IsHan}&&\\p{L}]]{3,32}");
    private final AccountMapper mapper;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
    private final String missingAccountHash = encoder.encode(UUID.randomUUID().toString());

    public Accounts(AccountMapper mapper) {
        this.mapper = mapper;
    }

    public void create(String name, String password) {
        create(name, password, false);
    }

    String register(String name, String password) {
        try {
            return create(name, password, true);
        } catch (DuplicateKeyException duplicate) {
            throw new ApiException(ErrorCode.ACCOUNT_EXISTS);
        }
    }

    private String create(String name, String password, boolean selfService) {
        String login = loginName(name);
        String secret = validPassword(password);
        if (selfService && (!PUBLIC_NAME.matcher(login).matches() || secret.codePointCount(0, secret.length()) < 8
                || Params.trimUnicodeWhitespace(secret).isEmpty())) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED);
        }
        mapper.insert(login, encoder.encode(secret));
        return login;
    }

    SessionAccess.Account authenticate(String name, String password) {
        String secret = validPassword(password);
        var credentials = mapper.find(loginName(name));
        // Unknown accounts execute the same BCrypt work as a password mismatch.
        boolean matches = encoder.matches(secret, credentials == null ? missingAccountHash : credentials.passwordHash());
        if (credentials == null || !matches) throw new ApiException(ErrorCode.INVALID_CREDENTIALS);
        return new SessionAccess.Account(credentials.id(), credentials.loginName());
    }

    private static String loginName(String value) {
        String name = Params.trimUnicodeWhitespace(value);
        if (name == null || name.isEmpty() || name.codePointCount(0, name.length()) > 64
                || !StandardCharsets.UTF_8.newEncoder().canEncode(name)) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED);
        }
        return name;
    }

    private static String validPassword(String value) {
        if (value == null || value.isEmpty() || value.length() > 72
                || !StandardCharsets.UTF_8.newEncoder().canEncode(value)
                || value.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED);
        }
        return value;
    }
}
