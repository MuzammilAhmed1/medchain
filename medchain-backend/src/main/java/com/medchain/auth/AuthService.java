package com.medchain.auth;

import com.medchain.auth.dto.AuthResponse;
import com.medchain.auth.dto.LoginRequest;
import com.medchain.auth.dto.RegisterRequest;
import com.medchain.auth.dto.UserResponse;
import com.medchain.common.exception.BadRequestException;
import com.medchain.common.exception.ForbiddenActionException;
import com.medchain.org.Organization;
import com.medchain.org.OrganizationRepository;
import com.medchain.org.OrgType;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository userRepository;
    private final OrganizationRepository organizationRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        String normalizedEmail = request.email().trim().toLowerCase();
        String trimmedName = request.name().trim();
        String trimmedOrgName = request.organizationName().trim();

        if (userRepository.existsByEmail(normalizedEmail)) {
            throw new BadRequestException("An account with this email already exists.");
        }

        Role role = request.effectiveRole();
        if (role == Role.ADMIN) {
            throw new ForbiddenActionException("Administrator accounts cannot be created via public registration.");
        }

        OrgType targetOrgType = switch (role) {
            case ADMIN -> OrgType.ADMIN;
            case MANUFACTURER -> OrgType.MANUFACTURER;
            case DISTRIBUTOR -> OrgType.DISTRIBUTOR;
            case PHARMACY -> OrgType.PHARMACY;
        };

        if (request.organizationType() != null && request.organizationType() != targetOrgType) {
            throw new BadRequestException("Organization type must match the selected account role.");
        }

        if (organizationRepository.findByName(trimmedOrgName).isPresent()) {
            throw new BadRequestException(
                    "An organization named '" + trimmedOrgName + "' is already registered. Please choose a distinct organization name.");
        }

        Organization organization = organizationRepository.save(Organization.builder()
                .name(trimmedOrgName)
                .type(targetOrgType)
                .build());

        User user = userRepository.save(User.builder()
                .name(trimmedName)
                .email(normalizedEmail)
                .passwordHash(passwordEncoder.encode(request.password()))
                .role(role)
                .organization(organization)
                .build());

        String token = jwtService.generateToken(user);
        return new AuthResponse(token, UserResponse.from(user));
    }

    public AuthResponse login(LoginRequest request) {
        String normalizedEmail = request.email().trim().toLowerCase();
        authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(normalizedEmail, request.password()));

        User user = userRepository.findByEmail(normalizedEmail)
                .orElseThrow(() -> new BadRequestException("Invalid email or password."));

        String token = jwtService.generateToken(user);
        return new AuthResponse(token, UserResponse.from(user));
    }
}
