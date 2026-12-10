package com.aisupport.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.aisupport.auth.config.JwtConfig;
import com.aisupport.auth.dto.request.LoginRequest;
import com.aisupport.auth.dto.request.RefreshRequest;
import com.aisupport.auth.dto.request.RegisterRequest;
import com.aisupport.auth.entity.RefreshToken;
import com.aisupport.auth.entity.User;
import com.aisupport.auth.exception.AuthException;
import com.aisupport.auth.mapper.UserMapper;
import com.aisupport.auth.repository.LoginAuditRepository;
import com.aisupport.auth.repository.RefreshTokenRepository;
import com.aisupport.auth.repository.UserRepository;

class AuthServiceTest {

    private UserRepository userRepository;
    private PasswordEncoder passwordEncoder;
    private JwtService jwtService;
    private RefreshTokenRepository refreshTokenRepository;
    private LoginAuditRepository loginAuditRepository;
    private AuthService authService;
    private JwtConfig jwtConfig;
    private UserMapper userMapper;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        passwordEncoder = mock(PasswordEncoder.class);
        jwtService = mock(JwtService.class);
        refreshTokenRepository = mock(RefreshTokenRepository.class);
        loginAuditRepository = mock(LoginAuditRepository.class);
        jwtConfig = mock(JwtConfig.class);
        userMapper = mock(UserMapper.class);
        
        authService = new AuthService(
                userRepository, 
                passwordEncoder, 
                jwtService, 
                refreshTokenRepository, 
                loginAuditRepository,
                jwtConfig,
                userMapper
        );
    }

    @Test
    void register_shouldRejectExistingEmail() {
        RegisterRequest request = new RegisterRequest();
        request.setEmail("test@example.com");
        request.setPassword("password123");
        request.setFullName("Test User");

        when(userRepository.existsByEmail("test@example.com")).thenReturn(true);

        assertThatThrownBy(() -> authService.register(request))
                .isInstanceOf(AuthException.class)
                .hasMessageContaining("Email is already in use");
    }

    @Test
    void login_shouldRejectInvalidPassword() {
        LoginRequest request = new LoginRequest();
        request.setEmail("test@example.com");
        request.setPassword("wrongpassword");

        User user = new User();
        user.setEmail("test@example.com");
        user.setPasswordHash("hashedpassword");
        user.setEnabled(true);
        user.setLocked(false);

        when(userRepository.findByEmail("test@example.com")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("wrongpassword", "hashedpassword")).thenReturn(false);

        assertThatThrownBy(() -> authService.login(request, "127.0.0.1"))
                .isInstanceOf(AuthException.class)
                .hasMessageContaining("Invalid email or password");
    }

    @Test
    void refresh_whenRevokedTokenReplayed_shouldRevokeAllUserTokens() {
        User user = new User();
        user.setId(7L);
        user.setEnabled(true);
        user.setLocked(false);

        RefreshToken revokedToken = RefreshToken.builder()
                .id(1L)
                .user(user)
                .token("hashed-token")
                .familyId("fam-1")
                .revoked(true)
                .expiresAt(Instant.now().plusSeconds(3600))
                .build();

        RefreshRequest request = new RefreshRequest();
        request.setRefreshToken("raw-token");

        when(jwtService.hashRefreshToken("raw-token")).thenReturn("hashed-token");
        when(refreshTokenRepository.findByTokenForUpdate("hashed-token")).thenReturn(Optional.of(revokedToken));

        assertThatThrownBy(() -> authService.refresh(request))
                .isInstanceOf(AuthException.class)
                .hasMessageContaining("Refresh token reuse detected");

        verify(refreshTokenRepository).deleteAllByUserId(7L);
        verify(jwtService, never()).generateAccessToken(any());
    }

    @Test
    void refresh_whenValidToken_shouldMarkOldTokenRevokedInsteadOfDeleting() {
        User user = new User();
        user.setId(7L);
        user.setEnabled(true);
        user.setLocked(false);

        RefreshToken oldToken = RefreshToken.builder()
                .id(1L)
                .user(user)
                .token("hashed-old")
                .familyId("fam-1")
                .revoked(false)
                .expiresAt(Instant.now().plusSeconds(3600))
                .build();

        RefreshToken newToken = RefreshToken.builder()
                .id(2L)
                .user(user)
                .token("hashed-new")
                .rawToken("raw-new")
                .familyId("fam-1")
                .expiresAt(Instant.now().plusSeconds(3600))
                .build();

        RefreshRequest request = new RefreshRequest();
        request.setRefreshToken("raw-old");

        when(jwtService.hashRefreshToken("raw-old")).thenReturn("hashed-old");
        when(refreshTokenRepository.findByTokenForUpdate("hashed-old")).thenReturn(Optional.of(oldToken));
        when(jwtService.verifyRefreshTokenExpiration(oldToken)).thenReturn(oldToken);
        when(jwtService.generateAccessToken(user)).thenReturn("new-access");
        when(jwtService.generateRefreshToken(user, "fam-1")).thenReturn(newToken);
        when(jwtConfig.getAccessTokenExpirationMs()).thenReturn(900000L);

        var response = authService.refresh(request);

        assertThat(response.getAccessToken()).isEqualTo("new-access");
        assertThat(response.getRefreshToken()).isEqualTo("raw-new");
        assertThat(oldToken.isRevoked()).isTrue();
        verify(refreshTokenRepository).save(oldToken);
        verify(refreshTokenRepository, never()).delete(oldToken);
    }
}
