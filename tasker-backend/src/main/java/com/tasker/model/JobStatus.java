package com.tasker.model;

/** Every status a job can have. What each one means and how a job moves between them: docs/FLOWS.md, section 1. */
public enum JobStatus {
    REQUESTED, ACCEPTED, BOOKED, ON_THE_WAY, INSPECTING, IN_PROGRESS, RETURN_DUE,
    AWAITING_CONFIRMATION, DISPUTED, COMPLETED, CANCELLED
}
