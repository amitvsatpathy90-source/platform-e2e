package io.platform.e2e.orchestrator.runstore;

/**
 * Approvals are single-use across restarts.
 */
public final class ApprovalAlreadyUsedException extends RuntimeException {

    public ApprovalAlreadyUsedException(String approvalId) {

        super("approval already used: " + approvalId);
    }
}
