package com.approval.security;

import com.approval.entity.User;
import com.approval.exception.UnauthorizedException;
import com.approval.repository.UserRepository;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CurrentUserService {

    private final UserRepository userRepository;

    public CurrentUserService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Transactional(readOnly = true)
    public User requireActiveCurrentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new UnauthorizedException("Authentication is required");
        }

        String email = authentication.getName();
        if (email == null || "anonymousUser".equalsIgnoreCase(email)) {
            throw new UnauthorizedException("Authentication is required");
        }

        User user = userRepository.findByEmailIgnoreCase(email)
            .orElseThrow(() -> new UnauthorizedException("Authenticated user no longer exists"));

        if (!user.isActive()) {
            throw new UnauthorizedException("User account is inactive");
        }

        return user;
    }
}
