package com.tasker.job;

import com.tasker.model.Job;

/** So that the client is never promised an automatic payment that our team will stop. */
public interface PayoutForecast {

    /** @param job its work is finished */
    boolean willBeChecked(Job job);
}
