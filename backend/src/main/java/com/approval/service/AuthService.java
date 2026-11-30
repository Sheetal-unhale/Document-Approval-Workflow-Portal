package com.approval.service;

import com.approval.dto.request.ChangePasswordRequest;
import com.approval.dto.request.LoginRequest;
import com.approval.dto.request.RegisterRequest;
import com.approval.dto.response.AuthResponse;
import com.approval.dto.response.UserSummaryResponse;
import com.approval.entity.Role;
import com.approval.entity.RoleName;
import com.approval.entity.User;
import com.approval.exception.BadRequestException;
import com.approval.exception.ConflictException;
import com.approval.exception.ResourceNotFoundException;
import com.approval.exception.UnauthorizedException;
import com.approval.repository.RoleRepository;
import com.approval.repository.UserRepository;
import com.approval.security.JwtService;
import com.approval.security.TokenBlacklistService;
import java.time.Instant;
import java.util.Locale;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final TokenBlacklistService tokenBlacklistService;

    public AuthService(
            UserRepository userRepository,
            RoleRepository roleRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService,
            TokenBlacklistService tokenBlacklistService) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.tokenBlacklistService = tokenBlacklistService;
    }

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new ConflictException("An account with email '" + normalizedEmail + "' already exists");
        }

        // Public signup strictly assigns SUBMITTER only
        Role submitterRole = roleRepository.findByName(RoleName.SUBMITTER)
            .orElseThrow(() -> new IllegalStateException("SUBMITTER role is not seeded in the database"));

        User user = new User();
        user.setFullName(request.fullName().trim());
        user.setEmail(normalizedEmail);
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setActive(true);
        user.setMustChangePassword(false);
        user.addRole(submitterRole);

        User saved = userRepository.save(user);
        String token = jwtService.generateToken(saved);
        return AuthResponse.of(token, jwtService.getExpirationMs(), UserSummaryResponse.fromEntity(saved));
    }

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest request) {
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        User user = userRepository.findByEmailIgnoreCase(normalizedEmail)
            .orElseThrow(() -> new UnauthorizedException("Invalid email or password"));

        if (!user.isActive()) {
            throw new UnauthorizedException("User account is deactivated");
        }

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new UnauthorizedException("Invalid email or password");
        }

        String token = jwtService.generateToken(user);
        return AuthResponse.of(token, jwtService.getExpirationMs(), UserSummaryResponse.fromEntity(user));
    }

    @Transactional(readOnly = true)
    public UserSummaryResponse getCurrentUser(String email) {
        if (!StringUtils.hasText(email)) {
            throw new UnauthorizedException("Authentication is required");
        }
        User user = userRepository.findByEmailIgnoreCase(email)
            .orElseThrow(() -> new ResourceNotFoundException("User not found for email: " + email));
        return UserSummaryResponse.fromEntity(user);
    }

    public void logout(String token) {
        if (StringUtils.hasText(token) && jwtService.isTokenValid(token)) {
            Instant expiresAt = jwtService.extractExpiration(token);
            tokenBlacklistService.revokeToken(token, expiresAt);
        }
    }

    @Transactional
    public UserSummaryResponse changePassword(String email, ChangePasswordRequest request) {
        User user = userRepository.findByEmailIgnoreCase(email)
            .orElseThrow(() -> new ResourceNotFoundException("User not found for email: " + email));

        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new UnauthorizedException("Current password is incorrect");
        }

        if (passwordEncoder.matches(request.newPassword(), user.getPasswordHash())) {
            throw new BadRequestException("New password must be different from current password");
        }

        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        user.setMustChangePassword(false);
        User saved = userRepository.save(user);
        return UserSummaryResponse.fromEntity(saved);
    }
}
