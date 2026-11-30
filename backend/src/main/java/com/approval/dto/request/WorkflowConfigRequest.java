package com.approval.dto.request;

import com.fasterxml.jackson.annotation.JsonAlias;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

@Schema(description = "Admin request to configure two distinct sequential approvers for a document type")
public record WorkflowConfigRequest(
    @NotNull(message = "Level 1 approver ID is required")
    @JsonAlias({"level1ApproverId"})
    Long approver1Id,

    @NotNull(message = "Level 2 approver ID is required")
    @JsonAlias({"level2ApproverId"})
    Long approver2Id
) {
}
