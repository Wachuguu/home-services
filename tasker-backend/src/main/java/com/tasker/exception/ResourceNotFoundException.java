package com.tasker.exception;

import java.util.Map;

/** Does not exist, or is not yours. The person cannot tell which. Details stay out of the message. */
public class ResourceNotFoundException extends RuntimeException {

    private static final Map<String, String> NAMES =
            Map.of("Setting", "setting", "Provider", "provider", "Job", "job", "Payment", "payment", "Refund", "refund", "User", "account", "ServiceCategory", "service");

    public ResourceNotFoundException(String resourceName, String fieldName, Object fieldValue) {
        super("We cannot find this " + NAMES.getOrDefault(resourceName, "item") + ".");
    }
}
