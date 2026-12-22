package com.tomato.auth;

import com.tomato.auth.dto.AuthResponse;
import com.tomato.auth.dto.LoginRequest;
import com.tomato.auth.entity.User;
import com.tomato.auth.entity.UserRole;
import com.tomato.auth.repository.UserRepository;
import com.tomato.auth.service.AuthService;
import com.tomato.common.exception.UnauthorizedException;
import com.tomato.config.AppProperties;
import com.tomato.customer.entity.Customer;
import com.tomato.customer.repository.CustomerRepository;
import com.tomato.restaurant.repository.RestaurantRepository;
import com.tomato.rider.repository.RiderRepository;
import com.tomato.security.JwtService;
import com.tomato.security.UserPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthAndJwtTest {

    @Mock private UserRepository userRepository;
    @Mock private CustomerRepository customerRepository;
    @Mock private RestaurantRepository restaurantRepository;
    @Mock private RiderRepository riderRepository;

    private JwtService jwtService;
    private PasswordEncoder passwordEncoder;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        AppProperties props = new AppProperties();
        props.getJwt().setSecret("test-jwt-secret-key-must-be-at-least-32-characters-long");
        props.getJwt().setExpirationSeconds(3600);
        jwtService = new JwtService(props);
        passwordEncoder = new BCryptPasswordEncoder();
        authService = new AuthService(userRepository, customerRepository, restaurantRepository,
                riderRepository, passwordEncoder, jwtService);
    }

    @Test
    void publicRegistrationCannotGrantAdmin() {
        var request = new com.tomato.auth.dto.RegisterRequest("ops@tomato.test", "secret123",
                UserRole.ADMIN, "Ops", null, null, null, null);
        assertThatThrownBy(() -> authService.register(request))
                .isInstanceOf(com.tomato.common.exception.BadRequestException.class);
        org.mockito.Mockito.verifyNoInteractions(userRepository);
    }

    @Test
    void legacyEvaluationAccountsCanOnlyUseTheirIssuedToken() {
        var request = new LoginRequest("eval-rider-0123abcd-99@tomato.local", "any-password");
        assertThatThrownBy(() -> authService.login(request)).isInstanceOf(UnauthorizedException.class);
        org.mockito.Mockito.verifyNoInteractions(userRepository);
    }

    @Test
    void validLoginReturnsUsableJwtWithRoleAndActorId() {
        UUID userId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        User user = new User(userId, "alice@tomato.test", passwordEncoder.encode("secret123"), UserRole.CUSTOMER, Instant.now());
        when(userRepository.findByEmailIgnoreCase("alice@tomato.test")).thenReturn(Optional.of(user));
        when(customerRepository.findByUserId(userId)).thenReturn(Optional.of(new Customer(customerId, userId, "Alice", "999", Instant.now())));

        AuthResponse response = authService.login(new LoginRequest("alice@tomato.test", "secret123"));

        assertThat(response.token()).isNotBlank();
        assertThat(response.role()).isEqualTo(UserRole.CUSTOMER);
        assertThat(response.actorId()).isEqualTo(customerId);

        UserPrincipal parsed = jwtService.parseToken(response.token());
        assertThat(parsed.getUserId()).isEqualTo(userId);
        assertThat(parsed.getActorId()).isEqualTo(customerId);
        assertThat(parsed.getRole()).isEqualTo(UserRole.CUSTOMER);
    }

    @Test
    void invalidCredentialsAreRejectedWithUnauthorized() {
        UUID userId = UUID.randomUUID();
        User user = new User(userId, "alice@tomato.test", passwordEncoder.encode("secret123"), UserRole.CUSTOMER, Instant.now());
        when(userRepository.findByEmailIgnoreCase("alice@tomato.test")).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> authService.login(new LoginRequest("alice@tomato.test", "wrong-pass")))
                .isInstanceOf(UnauthorizedException.class);
    }
}
