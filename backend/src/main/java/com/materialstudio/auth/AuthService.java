package com.materialstudio.auth;

import com.materialstudio.auth.dto.LoginRequest;
import com.materialstudio.auth.dto.LoginResponse;
import com.materialstudio.auth.dto.RegisterRequest;
import com.materialstudio.auth.dto.UserView;
import com.materialstudio.auth.mapper.UserMapper;
import com.materialstudio.auth.model.User;
import com.materialstudio.common.BizException;
import com.materialstudio.common.ErrorCode;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.ZoneId;

@Service
public class AuthService {
    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider tokens;
    private final LoginAttemptService attempts;

    public AuthService(UserMapper userMapper, PasswordEncoder passwordEncoder, JwtTokenProvider tokens,
                       LoginAttemptService attempts) {
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.tokens = tokens;
        this.attempts = attempts;
    }

    public UserView register(RegisterRequest req) {
        String username = req.username().trim();
        if (userMapper.findByUsername(username) != null) {
            throw new BizException(ErrorCode.USERNAME_TAKEN);
        }
        User user = new User();
        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode(req.password()));
        String display = req.displayName() == null || req.displayName().isBlank() ? username : req.displayName().trim();
        user.setDisplayName(display);
        try {
            userMapper.insert(user);
        } catch (DuplicateKeyException e) {
            throw new BizException(ErrorCode.USERNAME_TAKEN);
        }
        User saved = userMapper.findByUsername(username);
        return toView(saved);
    }

    public LoginResponse login(LoginRequest req) {
        String username = req.username().trim();
        attempts.checkAllowed(username);
        User user = userMapper.findByUsername(username);
        if (user == null || !passwordEncoder.matches(req.password(), user.getPasswordHash())) {
            attempts.recordFailure(username);
            throw new BizException(ErrorCode.INVALID_CREDENTIALS);
        }
        attempts.recordSuccess(username);
        String token = tokens.createToken(user.getId(), user.getUsername());
        return new LoginResponse(toView(user), token);
    }

    public UserView findView(long userId) {
        User user = userMapper.findById(userId);
        return user == null ? null : toView(user);
    }

    public static UserView toView(User u) {
        if (u == null) return null;
        var createdAt = u.getCreatedAt() == null ? null : u.getCreatedAt().atZone(ZoneId.of("Asia/Shanghai")).toOffsetDateTime();
        return new UserView(u.getId(), u.getUsername(), u.getDisplayName(), createdAt);
    }
}
