package com.brasil57.api.seed;

import com.brasil57.api.security.AdminOwner;
import com.brasil57.api.security.PasswordPolicy;
import com.brasil57.domain.StoreRole;
import com.brasil57.domain.StoreUser;
import com.brasil57.domain.StoreUserRole;
import com.brasil57.infrastructure.repository.StoreRoleRepository;
import com.brasil57.infrastructure.repository.StoreUserRepository;
import com.brasil57.infrastructure.repository.StoreUserRoleRepository;
import java.util.List;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class BootstrapAdmin {
    private final String bootstrapEmail;
    private final String bootstrapPassword;
    private final AdminOwner adminOwner;
    private final StoreUserRepository userRepository;
    private final StoreRoleRepository roleRepository;
    private final StoreUserRoleRepository userRoleRepository;
    private final PasswordEncoder passwordEncoder;

    public BootstrapAdmin(
            @Value("${brasil57.bootstrap-admin.email:}") String bootstrapEmail,
            @Value("${brasil57.bootstrap-admin.password:}") String bootstrapPassword,
            AdminOwner adminOwner,
            StoreUserRepository userRepository,
            StoreRoleRepository roleRepository,
            StoreUserRoleRepository userRoleRepository,
            PasswordEncoder passwordEncoder) {
        this.bootstrapEmail = bootstrapEmail;
        this.bootstrapPassword = bootstrapPassword;
        this.adminOwner = adminOwner;
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.userRoleRepository = userRoleRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public void run() {
        boolean emailBlank = bootstrapEmail == null || bootstrapEmail.isBlank();
        boolean passBlank = bootstrapPassword == null || bootstrapPassword.isBlank();
        if (emailBlank && passBlank) {
            return;
        }
        if (emailBlank || passBlank) {
            throw new IllegalStateException("Informe e-mail e senha apenas no bootstrap inicial; remova ambas as variáveis depois.");
        }
        if (!adminOwner.matches(bootstrapEmail)) {
            throw new IllegalStateException("E-mail administrativo não autorizado.");
        }
        if (!PasswordPolicy.isValid(bootstrapPassword)) {
            throw new IllegalStateException("Credenciais administrativas iniciais inválidas.");
        }

        String email = adminOwner.email();
        String normalizedEmail = email.toUpperCase(Locale.ROOT);

        StoreRole adminRole = roleRepository.findByNormalizedName("ADMINISTRATOR").orElseGet(() -> {
            StoreRole role = new StoreRole();
            role.setName("Administrator");
            role.setNormalizedName("ADMINISTRATOR");
            return roleRepository.saveAndFlush(role);
        });

        List<StoreUser> existingAdmins = userRepository.findUsersInRole("ADMINISTRATOR");
        if (existingAdmins.size() > 1
                || (existingAdmins.size() == 1 && !existingAdmins.get(0).getEmail().equalsIgnoreCase(email))) {
            throw new IllegalStateException("Já existe outra conta administrativa. Remova as credenciais de bootstrap e investigue a divergência.");
        }

        StoreUser existing = userRepository.findByNormalizedEmail(normalizedEmail).orElse(null);
        if (existing != null) {
            List<String> roles = userRoleRepository.findRoleNamesByUserId(existing.getId());
            if (roles.contains("Administrator")) {
                throw new IllegalStateException("Administrador já criado. Remova BOOTSTRAP_ADMIN_PASSWORD do ambiente antes de executar nova migração.");
            }
            throw new IllegalStateException("O e-mail de bootstrap já pertence a uma conta existente. Escolha outro e-mail e investigue a conta antes de prosseguir.");
        }

        StoreUser user = new StoreUser();
        user.setUserName(email);
        user.setNormalizedUserName(normalizedEmail);
        user.setEmail(email);
        user.setNormalizedEmail(normalizedEmail);
        user.setEmailConfirmed(true);
        user.setFullName("");
        user.setPasswordHash(passwordEncoder.encode(bootstrapPassword));
        userRepository.saveAndFlush(user);

        userRoleRepository.saveAndFlush(new StoreUserRole(user.getId(), adminRole.getId()));
    }
}
