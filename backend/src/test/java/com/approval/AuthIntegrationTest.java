package com.approval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.approval.config.AdminBootstrapRunner;
import com.approval.entity.Role;
import com.approval.entity.RoleName;
import com.approval.entity.User;
import com.approval.repository.RoleRepository;
import com.approval.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class AuthIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private AdminBootstrapRunner adminBootstrapRunner;

    @Test
    void publicRegisterCreatesSubmitterWithBcryptAndHttpOnlyCookieAndNeverExposesPassword() throws Exception {
        String payload = """
            {
              "fullName": "Alice Submitter",
              "email": "Alice.Submitter@approval.local",
              "password": "Submitter123!"
            }
            """;

        MvcResult result = mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(payload))
            .andExpect(status().isCreated())
            .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("approval_token=")))
            .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("HttpOnly")))
            .andExpect(jsonPath("$.accessToken").isNotEmpty())
            .andExpect(jsonPath("$.tokenType").value("Bearer"))
            .andExpect(jsonPath("$.user.email").value("alice.submitter@approval.local"))
            .andExpect(jsonPath("$.user.fullName").value("Alice Submitter"))
            .andExpect(jsonPath("$.user.roles.length()").value(1))
            .andExpect(jsonPath("$.user.roles[0]").value("SUBMITTER"))
            .andExpect(jsonPath("$.user.passwordHash").doesNotExist())
            .andExpect(jsonPath("$.user.password").doesNotExist())
            .andReturn();

        String responseBody = result.getResponse().getContentAsString();
        assertThat(responseBody).doesNotContain("Submitter123!");
        assertThat(responseBody).doesNotContain("passwordHash");

        User saved = userRepository.findByEmailIgnoreCase("alice.submitter@approval.local").orElseThrow();
        assertThat(passwordEncoder.matches("Submitter123!", saved.getPasswordHash())).isTrue();
        assertThat(saved.hasRole(RoleName.SUBMITTER)).isTrue();
        assertThat(saved.hasRole(RoleName.ADMIN)).isFalse();
    }

    @Test
    void blocksRoleEscalationInPublicRegisterAndEnforcesBackendAdminPermission() throws Exception {
        String maliciousPayload = """
            {
              "fullName": "Mallory Attacker",
              "email": "mallory@approval.local",
              "password": "Attacker123!",
              "role": "ADMIN",
              "roles": ["ADMIN", "APPROVER"]
            }
            """;

        MvcResult registerResult = mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(maliciousPayload))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.user.roles.length()").value(1))
            .andExpect(jsonPath("$.user.roles[0]").value("SUBMITTER"))
            .andReturn();

        JsonNode json = objectMapper.readTree(registerResult.getResponse().getContentAsString());
        String token = json.get("accessToken").asText();

        // Attempt to invoke an ADMIN-only endpoint using the registered user's real JWT
        String adminActionPayload = """
            {
              "code": "ESCALATED_TYPE",
              "name": "Escalated Document Type"
            }
            """;

        mockMvc.perform(post("/api/v1/document-types")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(adminActionPayload))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.status").value(403))
            .andExpect(jsonPath("$.error").value("FORBIDDEN"));
    }

    @Test
    void rejectsDuplicateEmailAndWeakPasswordsDuringRegistration() throws Exception {
        String firstPayload = """
            {
              "fullName": "First User",
              "email": "duplicate@approval.local",
              "password": "ValidPass123!"
            }
            """;

        mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(firstPayload))
            .andExpect(status().isCreated());

        String duplicateCasePayload = """
            {
              "fullName": "Second User",
              "email": "DUPLICATE@approval.local",
              "password": "ValidPass123!"
            }
            """;

        mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(duplicateCasePayload))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.status").value(409))
            .andExpect(jsonPath("$.error").value("CONFLICT"));

        String weakPasswordPayload = """
            {
              "fullName": "Weak Pass User",
              "email": "weak@approval.local",
              "password": "short"
            }
            """;

        mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(weakPasswordPayload))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.status").value(400))
            .andExpect(jsonPath("$.fieldErrors.password").isNotEmpty());
    }

    @Test
    void loginMeAndLogoutFlowInvalidatesJwtTokenAndClearsCookie() throws Exception {
        String registerPayload = """
            {
              "fullName": "Bob Submitter",
              "email": "bob@approval.local",
              "password": "BobPassword123"
            }
            """;

        mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(registerPayload))
            .andExpect(status().isCreated());

        // Invalid password -> 401
        String wrongLoginPayload = """
            {
              "email": "bob@approval.local",
              "password": "WrongPassword999"
            }
            """;

        mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(wrongLoginPayload))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.status").value(401))
            .andExpect(jsonPath("$.error").value("UNAUTHORIZED"));

        // Valid login -> 200 OK
        String validLoginPayload = """
            {
              "email": "bob@approval.local",
              "password": "BobPassword123"
            }
            """;

        MvcResult loginResult = mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(validLoginPayload))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.accessToken").isNotEmpty())
            .andExpect(jsonPath("$.user.email").value("bob@approval.local"))
            .andReturn();

        String token = objectMapper.readTree(loginResult.getResponse().getContentAsString())
            .get("accessToken").asText();

        // GET /api/auth/me with Bearer header
        mockMvc.perform(get("/api/auth/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.email").value("bob@approval.local"))
            .andExpect(jsonPath("$.fullName").value("Bob Submitter"))
            .andExpect(jsonPath("$.roles[0]").value("SUBMITTER"))
            .andExpect(jsonPath("$.passwordHash").doesNotExist());

        // GET /api/auth/me with HttpOnly Cookie
        mockMvc.perform(get("/api/auth/me")
                .cookie(new Cookie("approval_token", token)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.email").value("bob@approval.local"));

        // POST /api/auth/logout -> invalidates JWT
        mockMvc.perform(post("/api/auth/logout")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
            .andExpect(status().isOk())
            .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("Max-Age=0")))
            .andExpect(jsonPath("$.message").value("Logged out successfully"));

        // Reusing revoked token must return 401 Unauthorized
        mockMvc.perform(get("/api/auth/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void bootstrappedAdminCanLoginAndAccessAdminEndpointsAndApproverCanChangeInitialPassword() throws Exception {
        adminBootstrapRunner.bootstrapAdminIfConfigured(
            "seeded.admin@approval.local",
            "AdminStrongPass123!",
            "Seeded Admin"
        );

        String adminLogin = """
            {
              "email": "seeded.admin@approval.local",
              "password": "AdminStrongPass123!"
            }
            """;

        MvcResult adminLoginResult = mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(adminLogin))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.user.roles", containsInAnyOrder("ADMIN")))
            .andReturn();

        String adminToken = objectMapper.readTree(adminLoginResult.getResponse().getContentAsString())
            .get("accessToken").asText();

        // Admin can create a new document type via JWT
        String createDocTypePayload = """
            {
              "code": "VENDOR_CONTRACT",
              "name": "Vendor Contract",
              "description": "Vendor legal agreement"
            }
            """;

        mockMvc.perform(post("/api/v1/document-types")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(createDocTypePayload))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.code").value("VENDOR_CONTRACT"));

        // Approver with must_change_password = true can log in and change password
        Role approverRole = roleRepository.findByName(RoleName.APPROVER).orElseThrow();
        User approver = new User();
        approver.setFullName("Initial Approver");
        approver.setEmail("approver.init@approval.local");
        approver.setPasswordHash(passwordEncoder.encode("InitialTemp123!"));
        approver.setActive(true);
        approver.setMustChangePassword(true);
        approver.addRole(approverRole);
        userRepository.saveAndFlush(approver);

        MvcResult approverLogin = mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "email": "approver.init@approval.local",
                      "password": "InitialTemp123!"
                    }
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.user.mustChangePassword").value(true))
            .andReturn();

        String approverToken = objectMapper.readTree(approverLogin.getResponse().getContentAsString())
            .get("accessToken").asText();

        mockMvc.perform(post("/api/auth/change-password")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + approverToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "currentPassword": "InitialTemp123!",
                      "newPassword": "UpdatedApprover456!"
                    }
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.mustChangePassword").value(false));
    }
}
