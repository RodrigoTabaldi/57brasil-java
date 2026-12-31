package com.brasil57.api.controller;

import com.brasil57.api.security.AdminOwner;
import com.brasil57.api.security.PasswordPolicy;
import com.brasil57.api.security.SameOriginHelper;
import com.brasil57.api.security.UserSessionService;
import com.brasil57.domain.CustomerAddress;
import com.brasil57.domain.StoreUser;
import com.brasil57.infrastructure.repository.CustomerAddressRepository;
import com.brasil57.infrastructure.repository.StoreUserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/account")
public class CustomerAccountController {
    private static final Logger log = LoggerFactory.getLogger(CustomerAccountController.class);
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private static final Set<String> STATES = Set.of(
            "AC", "AL", "AP", "AM", "BA", "CE", "DF", "ES", "GO", "MA", "MT", "MS", "MG",
            "PA", "PB", "PR", "PE", "PI", "RJ", "RN", "RS", "RO", "RR", "SC", "SP", "SE", "TO"
    );

    public record ProfileDto(UUID id, String fullName, String email, String phoneNumber, String cpf) {}
    public record AddressDto(
            UUID id, UUID userId, String recipient, String cpf, String phone, String cep,
            String street, String number, String complement, String neighborhood, String city, String state,
            boolean isDefault) {}
    public record AddressInput(
            String recipient, String cpf, String phone, String cep, String street, String number,
            String complement, String neighborhood, String city, String state, boolean isDefault) {}
    public record RegisterInput(String fullName, String email, String phone, String cpf, String password, String confirmPassword) {}
    public record LoginInput(String email, String password) {}
    public record ProfileInput(String fullName, String phone, String cpf) {}
    public record EmailInput(String email) {}
    public record ResetInput(String email, String token, String password) {}

    private final StoreUserRepository userRepository;
    private final CustomerAddressRepository addressRepository;
    private final PasswordEncoder passwordEncoder;
    private final UserSessionService sessionService;
    private final AdminOwner adminOwner;
    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate txTemplate;

    private final String environment;
    private final String storefrontUrl;
    private final String smtpHost;
    private final int smtpPort;
    private final String smtpFrom;
    private final String smtpUser;
    private final String smtpPassword;
    private final boolean smtpEnableSsl;

    public CustomerAccountController(
            StoreUserRepository userRepository,
            CustomerAddressRepository addressRepository,
            PasswordEncoder passwordEncoder,
            UserSessionService sessionService,
            AdminOwner adminOwner,
            JdbcTemplate jdbcTemplate,
            PlatformTransactionManager txManager,
            @Value("${brasil57.environment:Production}") String environment,
            @Value("${brasil57.storefront.url:}") String storefrontUrl,
            @Value("${brasil57.smtp.host:}") String smtpHost,
            @Value("${brasil57.smtp.port:587}") int smtpPort,
            @Value("${brasil57.smtp.from:}") String smtpFrom,
            @Value("${brasil57.smtp.user:}") String smtpUser,
            @Value("${brasil57.smtp.password:}") String smtpPassword,
            @Value("${brasil57.smtp.enable-ssl:true}") boolean smtpEnableSsl) {
        this.userRepository = userRepository;
        this.addressRepository = addressRepository;
        this.passwordEncoder = passwordEncoder;
        this.sessionService = sessionService;
        this.adminOwner = adminOwner;
        this.jdbcTemplate = jdbcTemplate;
        this.txTemplate = new TransactionTemplate(txManager);
        this.environment = environment;
        this.storefrontUrl = storefrontUrl;
        this.smtpHost = smtpHost;
        this.smtpPort = smtpPort;
        this.smtpFrom = smtpFrom;
        this.smtpUser = smtpUser;
        this.smtpPassword = smtpPassword;
        this.smtpEnableSsl = smtpEnableSsl;
    }

    @GetMapping("/addresses")
    public ResponseEntity<?> listAddresses() {
        UUID userId = sessionService.currentUserId();
        if (userId == null) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        List<AddressDto> list = addressRepository.findTop50ByUserIdOrderByIsDefaultDescRecipientAsc(userId).stream()
                .map(CustomerAccountController::toDto)
                .toList();
        return ResponseEntity.ok(list);
    }

    @PostMapping("/addresses")
    public ResponseEntity<?> createAddress(@RequestBody AddressInput input, HttpServletRequest request) {
        if (!SameOriginHelper.isSameOrigin(request)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        UUID userId = sessionService.currentUserId();
        if (userId == null) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        CustomerAddress address = normalizeAddress(input);
        if (address == null) return ResponseEntity.badRequest().body(Map.of("message", "Confira os dados do endereço."));
        address.setUserId(userId);

        CustomerAddress saved = txTemplate.execute(status -> {
            jdbcTemplate.execute("SELECT pg_advisory_xact_lock(hashtextextended('" + userId + "', 0))");
            if (address.isDefault()) {
                addressRepository.clearDefaultForUser(userId);
            }
            return addressRepository.saveAndFlush(address);
        });
        return ResponseEntity.created(URI.create("/api/v1/account/addresses/" + saved.getId())).body(toDto(saved));
    }

    @PutMapping("/addresses/{id}")
    public ResponseEntity<?> updateAddress(@PathVariable UUID id, @RequestBody AddressInput input, HttpServletRequest request) {
        if (!SameOriginHelper.isSameOrigin(request)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        UUID userId = sessionService.currentUserId();
        if (userId == null) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        CustomerAddress updated = normalizeAddress(input);
        if (updated == null) return ResponseEntity.badRequest().body(Map.of("message", "Confira os dados do endereço."));

        CustomerAddress saved = txTemplate.execute(status -> {
            jdbcTemplate.execute("SELECT pg_advisory_xact_lock(hashtextextended('" + userId + "', 0))");
            CustomerAddress address = addressRepository.findByIdAndUserId(id, userId).orElse(null);
            if (address == null) return null;
            if (updated.isDefault()) {
                addressRepository.clearDefaultForUserExcept(userId, id);
            }
            address.setRecipient(updated.getRecipient());
            address.setCpf(updated.getCpf());
            address.setPhone(updated.getPhone());
            address.setCep(updated.getCep());
            address.setStreet(updated.getStreet());
            address.setNumber(updated.getNumber());
            address.setComplement(updated.getComplement());
            address.setNeighborhood(updated.getNeighborhood());
            address.setCity(updated.getCity());
            address.setState(updated.getState());
            address.setDefault(updated.isDefault());
            return addressRepository.saveAndFlush(address);
        });
        if (saved == null) return ResponseEntity.notFound().build();
        return ResponseEntity.ok(toDto(saved));
    }

    @DeleteMapping("/addresses/{id}")
    public ResponseEntity<Void> deleteAddress(@PathVariable UUID id, HttpServletRequest request) {
        if (!SameOriginHelper.isSameOrigin(request)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        UUID userId = sessionService.currentUserId();
        if (userId == null) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        Integer deleted = txTemplate.execute(s -> addressRepository.deleteByIdAndUserId(id, userId));
        return (deleted == null || deleted == 0) ? ResponseEntity.notFound().build() : ResponseEntity.noContent().build();
    }

    @PostMapping("/register")
    public ResponseEntity<?> register(@RequestBody RegisterInput input, HttpServletRequest request, HttpServletResponse response) {
        if (!SameOriginHelper.isSameOrigin(request)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        String email = input != null && input.email() != null ? input.email().trim().toLowerCase(Locale.ROOT) : null;
        String phone = phoneDigits(input != null ? input.phone() : null);
        String cpf = digits(input != null ? input.cpf() : null);

        if (input == null
                || input.fullName() == null || input.fullName().isBlank()
                || input.fullName().trim().length() < 2 || input.fullName().trim().length() > 160
                || email == null || email.isBlank() || !EMAIL_PATTERN.matcher(email).matches()
                || phone.length() < 10 || phone.length() > 11
                || (!cpf.isEmpty() && !validCpf(cpf))
                || input.password() == null || !input.password().equals(input.confirmPassword())) {
            return GlobalExceptionHandler.validationProblem(Map.of("form", List.of("Confira nome, e-mail, telefone, CPF e confirmação da senha.")));
        }
        if (adminOwner.matches(email)) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message", "E-mail ou CPF já cadastrado."));
        }
        if (!PasswordPolicy.isValid(input.password())) {
            return GlobalExceptionHandler.validationProblem(Map.of("form", List.of("A senha deve ter 12 caracteres, maiúscula, minúscula, número e símbolo.")));
        }

        String normalizedEmail = email.toUpperCase(Locale.ROOT);
        if (userRepository.findByNormalizedEmail(normalizedEmail).isPresent()) {
            return GlobalExceptionHandler.validationProblem(Map.of("form", List.of("E-mail ou CPF já cadastrado.")));
        }

        StoreUser user = new StoreUser();
        user.setUserName(email);
        user.setNormalizedUserName(normalizedEmail);
        user.setEmail(email);
        user.setNormalizedEmail(normalizedEmail);
        user.setFullName(input.fullName().trim());
        user.setPhoneNumber(phone);
        user.setCpf(cpf.isEmpty() ? null : cpf);
        user.setPasswordHash(passwordEncoder.encode(input.password()));
        try {
            userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException ex) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message", "E-mail ou CPF já cadastrado."));
        }
        sessionService.signIn(user, false, false, request, response);
        return ResponseEntity.ok(profile(user));
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody LoginInput input, HttpServletRequest request, HttpServletResponse response) {
        if (!SameOriginHelper.isSameOrigin(request)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        String email = input != null && input.email() != null ? input.email().trim().toLowerCase(Locale.ROOT) : "";
        StoreUser user = userRepository.findByNormalizedEmail(email.toUpperCase(Locale.ROOT)).orElse(null);
        if (user == null) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        if (!sessionService.checkPasswordWithLockout(user, input != null ? input.password() : null)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        sessionService.signIn(user, false, false, request, response);
        return ResponseEntity.ok(profile(user));
    }

    @GetMapping("/me")
    public ResponseEntity<?> me() {
        UUID userId = sessionService.currentUserId();
        if (userId == null) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        StoreUser user = userRepository.findById(userId).orElse(null);
        return user == null ? ResponseEntity.status(HttpStatus.UNAUTHORIZED).build() : ResponseEntity.ok(profile(user));
    }

    @PatchMapping("/me")
    public ResponseEntity<?> updateMe(@RequestBody ProfileInput input, HttpServletRequest request) {
        if (!SameOriginHelper.isSameOrigin(request)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        UUID userId = sessionService.currentUserId();
        if (userId == null) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        StoreUser user = userRepository.findById(userId).orElse(null);
        if (user == null) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();

        String phone = phoneDigits(input != null ? input.phone() : null);
        String cpf = digits(input != null ? input.cpf() : null);
        if (input == null || input.fullName() == null || input.fullName().isBlank()
                || input.fullName().trim().length() < 2 || input.fullName().trim().length() > 160
                || phone.length() < 10 || phone.length() > 11
                || (!cpf.isEmpty() && !validCpf(cpf))) {
            return ResponseEntity.badRequest().body(Map.of("message", "Dados de perfil inválidos."));
        }
        user.setFullName(input.fullName().trim());
        user.setPhoneNumber(phone);
        user.setCpf(cpf.isEmpty() ? null : cpf);
        try {
            userRepository.saveAndFlush(user);
            return ResponseEntity.ok(profile(user));
        } catch (DataIntegrityViolationException ex) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message", "CPF já cadastrado."));
        }
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request, HttpServletResponse response) {
        if (!SameOriginHelper.isSameOrigin(request)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        sessionService.signOut(request, response);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/forgot-password")
    public ResponseEntity<?> forgotPassword(@RequestBody EmailInput input, HttpServletRequest request) {
        if (!SameOriginHelper.isSameOrigin(request)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        boolean isDev = "Development".equalsIgnoreCase(environment);
        URI parsedStorefront = null;
        try {
            if (storefrontUrl != null && !storefrontUrl.isBlank()) {
                parsedStorefront = URI.create(storefrontUrl);
            }
        } catch (Exception ignored) {}

        if (smtpHost == null || smtpHost.isBlank()
                || smtpFrom == null || smtpFrom.isBlank()
                || parsedStorefront == null || !parsedStorefront.isAbsolute()
                || (!isDev && !"https".equalsIgnoreCase(parsedStorefront.getScheme()))) {
            return GlobalExceptionHandler.problem(HttpStatus.SERVICE_UNAVAILABLE, "Recuperação de senha indisponível.");
        }

        String email = input != null && input.email() != null ? input.email().trim().toLowerCase(Locale.ROOT) : "";
        StoreUser user = userRepository.findByNormalizedEmail(email.toUpperCase(Locale.ROOT)).orElse(null);
        if (user != null) {
            String token = sessionService.generatePasswordResetToken(user);
            String base = parsedStorefront.toString().replaceAll("/+$", "");
            String link = base + "/conta#email=" + URLEncoder.encode(user.getEmail(), StandardCharsets.UTF_8)
                    + "&token=" + URLEncoder.encode(token, StandardCharsets.UTF_8);
            try {
                JavaMailSenderImpl sender = new JavaMailSenderImpl();
                sender.setHost(smtpHost);
                sender.setPort(smtpPort);
                if (smtpUser != null && !smtpUser.isBlank()) {
                    sender.setUsername(smtpUser);
                    sender.setPassword(smtpPassword);
                }
                Properties props = sender.getJavaMailProperties();
                boolean useSsl = !isDev || smtpEnableSsl;
                props.put("mail.smtp.auth", String.valueOf(smtpUser != null && !smtpUser.isBlank()));
                props.put("mail.smtp.starttls.enable", String.valueOf(useSsl));
                props.put("mail.smtp.connectiontimeout", "3000");
                props.put("mail.smtp.timeout", "3000");

                SimpleMailMessage msg = new SimpleMailMessage();
                msg.setFrom(smtpFrom);
                msg.setTo(user.getEmail());
                msg.setSubject("Redefinir senha - 57 Brasil");
                msg.setText("Para redefinir sua senha, acesse: " + link);
                sender.send(msg);
            } catch (Exception ex) {
                log.warn("Falha ao enviar mensagem de recuperação de senha.");
            }
        }
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/reset-password")
    public ResponseEntity<?> resetPassword(@RequestBody ResetInput input, HttpServletRequest request) {
        if (!SameOriginHelper.isSameOrigin(request)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        String email = input != null && input.email() != null ? input.email().trim().toLowerCase(Locale.ROOT) : "";
        StoreUser user = userRepository.findByNormalizedEmail(email.toUpperCase(Locale.ROOT)).orElse(null);
        if (user == null) {
            return ResponseEntity.badRequest().body(Map.of("message", "Link inválido ou expirado."));
        }
        if (input == null || !PasswordPolicy.isValid(input.password()) || !sessionService.verifyPasswordResetToken(user, input.token())) {
            return ResponseEntity.badRequest().body(Map.of("message", "Link inválido ou senha fora dos requisitos."));
        }
        user.setPasswordHash(passwordEncoder.encode(input.password()));
        user.setSecurityStamp(UUID.randomUUID().toString());
        user.setAccessFailedCount(0);
        user.setLockoutEnd(null);
        userRepository.saveAndFlush(user);
        sessionService.invalidateSecurityStamp(user.getId());
        return ResponseEntity.noContent().build();
    }

    private static ProfileDto profile(StoreUser u) {
        return new ProfileDto(u.getId(), u.getFullName(), u.getEmail(), u.getPhoneNumber(), u.getCpf());
    }

    private static AddressDto toDto(CustomerAddress a) {
        return new AddressDto(
                a.getId(), a.getUserId(), a.getRecipient(), a.getCpf(), a.getPhone(), a.getCep(),
                a.getStreet(), a.getNumber(), a.getComplement(), a.getNeighborhood(), a.getCity(), a.getState(),
                a.isDefault()
        );
    }

    private static CustomerAddress normalizeAddress(AddressInput input) {
        if (input == null) return null;
        String cpf = digits(input.cpf());
        String phone = phoneDigits(input.phone());
        String cep = digits(input.cep());
        String state = input.state() != null ? input.state().trim().toUpperCase(Locale.ROOT) : null;
        if (!validText(input.recipient(), 160)
                || !validText(input.street(), 200)
                || !validText(input.number(), 30)
                || (input.complement() != null && input.complement().trim().length() > 100)
                || !validText(input.neighborhood(), 100)
                || !validText(input.city(), 100)
                || state == null || !STATES.contains(state)
                || cep.length() != 8 || !allAsciiDigits(cep)
                || phone.length() < 10 || phone.length() > 11 || !allAsciiDigits(phone)
                || (!cpf.isEmpty() && (!allAsciiDigits(cpf) || !validCpf(cpf)))) {
            return null;
        }
        CustomerAddress a = new CustomerAddress();
        a.setRecipient(input.recipient().trim());
        a.setCpf(cpf.isEmpty() ? null : cpf);
        a.setPhone(phone);
        a.setCep(cep);
        a.setStreet(input.street().trim());
        a.setNumber(input.number().trim());
        a.setComplement(input.complement() == null ? null : input.complement().trim());
        a.setNeighborhood(input.neighborhood().trim());
        a.setCity(input.city().trim());
        a.setState(state);
        a.setDefault(input.isDefault());
        return a;
    }

    private static boolean validText(String value, int max) {
        return value != null && !value.isBlank() && value.trim().length() <= max;
    }

    private static String digits(String value) {
        if (value == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Character.isDigit(c)) sb.append(c);
        }
        return sb.toString();
    }

    private static String phoneDigits(String value) {
        String d = digits(value);
        if ((d.length() == 12 || d.length() == 13) && d.startsWith("55")) {
            return d.substring(2);
        }
        return d;
    }

    private static boolean allAsciiDigits(String value) {
        return value.chars().allMatch(c -> c >= '0' && c <= '9');
    }

    public static boolean validCpf(String cpf) {
        if (cpf == null || cpf.length() != 11 || cpf.chars().distinct().count() == 1) {
            return false;
        }
        for (int n = 9; n <= 10; n++) {
            int sum = 0;
            for (int i = 0; i < n; i++) {
                sum += (cpf.charAt(i) - '0') * (n + 1 - i);
            }
            int check = (sum * 10) % 11;
            if (check == 10) check = 0;
            if (check != (cpf.charAt(n) - '0')) return false;
        }
        return true;
    }
}
