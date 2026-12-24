package com.tasker.model;

public enum JobStatus {
    REQUESTED, ACCEPTED, BOOKED, ON_THE_WAY, INSPECTING, IN_PROGRESS, RETURN_DUE,
    AWAITING_CONFIRMATION, DISPUTED, COMPLETED, CANCELLED,
    /** Old name. Task 3.4 removes it. */
    MATCHED
}
