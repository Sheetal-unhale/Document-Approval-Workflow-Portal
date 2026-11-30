package com.approval;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class BackendFoundationsIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void returns401WithConsistentErrorStructureWhenUnauthenticated() throws Exception {
        mockMvc.perform(get("/api/v1/document-types"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.status").value(401))
            .andExpect(jsonPath("$.error").value("UNAUTHORIZED"))
            .andExpect(jsonPath("$.message").isNotEmpty())
            .andExpect(jsonPath("$.path").value("/api/v1/document-types"))
            .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }

    @Test
    @WithMockUser(username = "submitter@approval.local", roles = {"SUBMITTER"})
    void returns403WithConsistentErrorStructureWhenForbiddenRoleAttemptsAdminAction() throws Exception {
        String payload = """
            {
              "code": "CAPEX_REQUEST",
              "name": "CapEx Request",
              "description": "Capital expenditure request"
            }
            """;

        mockMvc.perform(post("/api/v1/document-types")
                .contentType(MediaType.APPLICATION_JSON)
                .content(payload))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.status").value(403))
            .andExpect(jsonPath("$.error").value("FORBIDDEN"))
            .andExpect(jsonPath("$.path").value("/api/v1/document-types"))
            .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }

    @Test
    @WithMockUser(username = "admin@approval.local", roles = {"ADMIN"})
    void returns400WithFieldErrorsWhenBeanValidationFails() throws Exception {
        String invalidPayload = """
            {
              "code": "invalid-lowercase-code!",
              "name": "",
              "description": "Invalid code and blank name"
            }
            """;

        mockMvc.perform(post("/api/v1/document-types")
                .contentType(MediaType.APPLICATION_JSON)
                .content(invalidPayload))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.status").value(400))
            .andExpect(jsonPath("$.error").value("BAD_REQUEST"))
            .andExpect(jsonPath("$.path").value("/api/v1/document-types"))
            .andExpect(jsonPath("$.fieldErrors.code").isNotEmpty())
            .andExpect(jsonPath("$.fieldErrors.name").isNotEmpty());
    }

    @Test
    @WithMockUser(username = "admin@approval.local", roles = {"ADMIN"})
    void returns400WhenQueryParameterConstraintFailsOrJsonIsMalformed() throws Exception {
        mockMvc.perform(get("/api/v1/document-types").param("page", "-1"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.status").value(400))
            .andExpect(jsonPath("$.error").value("BAD_REQUEST"))
            .andExpect(jsonPath("$.fieldErrors").isNotEmpty());

        mockMvc.perform(post("/api/v1/document-types")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{malformed-json"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.status").value(400))
            .andExpect(jsonPath("$.error").value("BAD_REQUEST"))
            .andExpect(jsonPath("$.message").value("Malformed or unreadable request payload"));
    }

    @Test
    @WithMockUser(username = "submitter@approval.local", roles = {"SUBMITTER"})
    void returns404WhenResourceNotFound() throws Exception {
        mockMvc.perform(get("/api/v1/document-types/NON_EXISTENT_DOC_TYPE"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.status").value(404))
            .andExpect(jsonPath("$.error").value("NOT_FOUND"))
            .andExpect(jsonPath("$.message").value("Document type not found for code: NON_EXISTENT_DOC_TYPE"))
            .andExpect(jsonPath("$.path").value("/api/v1/document-types/NON_EXISTENT_DOC_TYPE"));
    }

    @Test
    @WithMockUser(username = "admin@approval.local", roles = {"ADMIN"})
    void returns409WhenCreatingDuplicateDocumentType() throws Exception {
        String duplicatePayload = """
            {
              "code": "INVOICE",
              "name": "Duplicate Invoice",
              "description": "Should conflict with existing INVOICE"
            }
            """;

        mockMvc.perform(post("/api/v1/document-types")
                .contentType(MediaType.APPLICATION_JSON)
                .content(duplicatePayload))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.status").value(409))
            .andExpect(jsonPath("$.error").value("CONFLICT"))
            .andExpect(jsonPath("$.message").value("Document type already exists with code: INVOICE"));
    }

    @Test
    @WithMockUser(username = "admin@approval.local", roles = {"ADMIN"})
    void returnsPaginatedDtoResponseAndAuditedTimestamps() throws Exception {
        mockMvc.perform(get("/api/v1/document-types").param("page", "0").param("size", "10"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content").isArray())
            .andExpect(jsonPath("$.content.length()").value(3))
            .andExpect(jsonPath("$.content[0].code").value("EMPLOYEE_LEAVE_REQUEST"))
            .andExpect(jsonPath("$.content[0].createdAt").isNotEmpty())
            .andExpect(jsonPath("$.content[0].updatedAt").isNotEmpty())
            .andExpect(jsonPath("$.page").value(0))
            .andExpect(jsonPath("$.size").value(10))
            .andExpect(jsonPath("$.totalElements").value(3))
            .andExpect(jsonPath("$.totalPages").value(1))
            .andExpect(jsonPath("$.first").value(true))
            .andExpect(jsonPath("$.last").value(true));

        String createPayload = """
            {
              "code": "EXPENSE_CLAIM",
              "name": "Expense Claim",
              "description": "Employee expense reimbursement claim",
              "active": true
            }
            """;

        mockMvc.perform(post("/api/v1/document-types")
                .contentType(MediaType.APPLICATION_JSON)
                .content(createPayload))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.id").isNumber())
            .andExpect(jsonPath("$.code").value("EXPENSE_CLAIM"))
            .andExpect(jsonPath("$.name").value("Expense Claim"))
            .andExpect(jsonPath("$.active").value(true))
            .andExpect(jsonPath("$.createdAt").isNotEmpty())
            .andExpect(jsonPath("$.updatedAt").isNotEmpty());
    }

    @Test
    void exposesOpenApiJsonSpecification() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.info.title").value("Document Approval Workflow Portal API"))
            .andExpect(jsonPath("$.info.version").value("v1"))
            .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.scheme").value("bearer"));
    }
}
