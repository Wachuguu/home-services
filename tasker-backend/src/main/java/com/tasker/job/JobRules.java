package com.tasker.job;

import com.tasker.catalogue.Catalogue.PricingType;
import com.tasker.exception.ApiException;
import com.tasker.model.JobStatus;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;

import java.util.*;

import static com.tasker.catalogue.Catalogue.PricingType.*;
import static com.tasker.job.JobRules.Role.*;
import static com.tasker.job.JobStep.*;
import static com.tasker.model.JobStatus.*;

/**
 * Every allowed change of a job, and nothing else. The numbers are the rows in docs/FLOWS.md, section 1.
 * JobRulesTest compares the two, so change the document first.
 */
public final class JobRules {

    /** ASKED is a provider who was chosen but has not answered yet. */
    public enum Role { CLIENT, PROVIDER, ASKED, ADMIN, SYSTEM }

    /** {@code id} is empty for steps that never change the status and so are not in the table. */
    public record Rule(String id, JobStep step, Role role, JobStatus from, JobStatus to, Set<PricingType> types) {}

    private static final Set<PricingType> ANY = EnumSet.allOf(PricingType.class);
    private static final Set<PricingType> QUOTES = EnumSet.of(QUOTE);
    private static final Set<PricingType> NOT_QUOTES = EnumSet.of(FIXED, HOURLY);

    public static final List<Rule> ALL = List.of(
            // Finding a provider
            stay("J2", CHOOSE_PROVIDER, CLIENT, REQUESTED),
            stay("J3", ASK_QUESTION, ASKED, REQUESTED),
            stay("J3", ANSWER_QUESTION, CLIENT, REQUESTED),
            stay("J4", DECLINE, ASKED, REQUESTED),
            stay("J4", WITHDRAW_REQUEST, CLIENT, REQUESTED),
            stay("J4", TIME_IS_UP, SYSTEM, REQUESTED),
            rule("J5", ACCEPT, ASKED, REQUESTED, ACCEPTED),
            // Paying
            stay(null, PAY, CLIENT, ACCEPTED),
            stay(null, PAY, CLIENT, INSPECTING, QUOTES),
            stay(null, PAY, CLIENT, IN_PROGRESS),
            rule("J6", PAYMENT_CONFIRMED, SYSTEM, ACCEPTED, BOOKED),
            rule("J7", WITHDRAW, PROVIDER, ACCEPTED, REQUESTED),
            rule("J7", TIME_IS_UP, SYSTEM, ACCEPTED, REQUESTED),
            // Before the visit
            rule("J8", SET_OFF, PROVIDER, BOOKED, ON_THE_WAY),
            rule("J9", ARRIVE, PROVIDER, BOOKED, IN_PROGRESS, NOT_QUOTES),
            rule("J9", ARRIVE, PROVIDER, ON_THE_WAY, IN_PROGRESS, NOT_QUOTES),
            rule("J9", ARRIVE, PROVIDER, BOOKED, INSPECTING, QUOTES),
            rule("J9", ARRIVE, PROVIDER, ON_THE_WAY, INSPECTING, QUOTES),
            rule("J9", ARRIVE, ADMIN, BOOKED, IN_PROGRESS, NOT_QUOTES),
            rule("J9", ARRIVE, ADMIN, ON_THE_WAY, IN_PROGRESS, NOT_QUOTES),
            rule("J9", ARRIVE, ADMIN, BOOKED, INSPECTING, QUOTES),
            rule("J9", ARRIVE, ADMIN, ON_THE_WAY, INSPECTING, QUOTES),
            rule("J10", WITHDRAW, PROVIDER, BOOKED, REQUESTED),
            rule("J10", WITHDRAW, PROVIDER, ON_THE_WAY, REQUESTED),
            rule("J10", NO_SHOW, CLIENT, BOOKED, REQUESTED),
            rule("J10", NO_SHOW, CLIENT, ON_THE_WAY, REQUESTED),
            rule("J11", CANCEL, CLIENT, BOOKED, CANCELLED),
            rule("J12", CANCEL, CLIENT, ON_THE_WAY, CANCELLED),
            stay(null, CLIENT_NOT_AVAILABLE, PROVIDER, ON_THE_WAY),
            rule("J13", DECIDE, ADMIN, ON_THE_WAY, CANCELLED),
            rule("J13", DECIDE, ADMIN, ON_THE_WAY, BOOKED),
            rule("J32", CANCEL, CLIENT, REQUESTED, CANCELLED),
            rule("J32", CANCEL, CLIENT, ACCEPTED, CANCELLED),
            rule("J32", CANCEL, ADMIN, REQUESTED, CANCELLED),
            rule("J32", CANCEL, ADMIN, ACCEPTED, CANCELLED),
            rule("J32", TIME_IS_UP, SYSTEM, REQUESTED, CANCELLED),
            rule("J32", TIME_IS_UP, SYSTEM, ACCEPTED, CANCELLED),
            rule("J33", CANCEL, ADMIN, BOOKED, CANCELLED),
            rule("J33", CANCEL, ADMIN, ON_THE_WAY, CANCELLED),
            rule("J33", TIME_IS_UP, SYSTEM, BOOKED, CANCELLED),
            rule("J33", TIME_IS_UP, SYSTEM, ON_THE_WAY, CANCELLED),
            // The shopping list, from payment until the work is finished
            stay(null, WRITE_SHOPPING_LIST, PROVIDER, BOOKED),
            stay(null, TICK_SHOPPING_LIST, CLIENT, BOOKED),
            stay(null, WRITE_SHOPPING_LIST, PROVIDER, ON_THE_WAY),
            stay(null, TICK_SHOPPING_LIST, CLIENT, ON_THE_WAY),
            stay(null, WRITE_SHOPPING_LIST, PROVIDER, INSPECTING, QUOTES),
            stay(null, TICK_SHOPPING_LIST, CLIENT, INSPECTING, QUOTES),
            stay(null, WRITE_SHOPPING_LIST, PROVIDER, IN_PROGRESS),
            stay(null, TICK_SHOPPING_LIST, CLIENT, IN_PROGRESS),
            stay(null, WRITE_SHOPPING_LIST, PROVIDER, RETURN_DUE, QUOTES),
            stay(null, TICK_SHOPPING_LIST, CLIENT, RETURN_DUE, QUOTES),
            // The quote
            stay("J14", SEND_QUOTE, PROVIDER, INSPECTING, QUOTES),
            rule("J15", PAYMENT_CONFIRMED, SYSTEM, INSPECTING, IN_PROGRESS, QUOTES),
            rule("J16", DECLINE_QUOTE, CLIENT, INSPECTING, COMPLETED, QUOTES),
            rule("J16", DECLINE_QUOTE, CLIENT, INSPECTING, AWAITING_CONFIRMATION, QUOTES),
            rule("J16", TIME_IS_UP, SYSTEM, INSPECTING, AWAITING_CONFIRMATION, QUOTES),
            stay(null, LEAVE_WITHOUT_QUOTE, PROVIDER, INSPECTING, QUOTES),
            rule("J17", DECIDE, ADMIN, INSPECTING, COMPLETED, QUOTES),
            rule("J17", DECIDE, ADMIN, INSPECTING, CANCELLED, QUOTES),
            // Changes during the work
            stay("J18", SEND_CHANGE, PROVIDER, IN_PROGRESS),
            stay("J18", SEND_CHANGE, CLIENT, IN_PROGRESS, EnumSet.of(FIXED)), // only a smaller size
            stay("J18", ANSWER_CHANGE, CLIENT, IN_PROGRESS),
            stay("J18", ANSWER_CHANGE, PROVIDER, IN_PROGRESS, EnumSet.of(FIXED)),
            stay("J18", PAYMENT_CONFIRMED, SYSTEM, IN_PROGRESS),
            stay("J18", TIME_IS_UP, SYSTEM, IN_PROGRESS),
            stay(null, REPORT_REQUEST, PROVIDER, IN_PROGRESS),
            rule("J19", CANCEL, CLIENT, IN_PROGRESS, CANCELLED, EnumSet.of(FIXED)),
            // The return visit
            stay(null, PROPOSE_RETURN, PROVIDER, IN_PROGRESS, QUOTES),
            rule("J20", AGREE_RETURN, CLIENT, IN_PROGRESS, RETURN_DUE, QUOTES),
            stay("J21", PROPOSE_RETURN, CLIENT, RETURN_DUE, QUOTES),
            stay("J21", PROPOSE_RETURN, PROVIDER, RETURN_DUE, QUOTES),
            stay("J21", AGREE_RETURN, CLIENT, RETURN_DUE, QUOTES),
            stay("J21", AGREE_RETURN, PROVIDER, RETURN_DUE, QUOTES),
            stay("J34", SET_OFF, PROVIDER, RETURN_DUE, QUOTES),
            rule("J22", ARRIVE, PROVIDER, RETURN_DUE, IN_PROGRESS, QUOTES),
            rule("J22", ARRIVE, ADMIN, RETURN_DUE, IN_PROGRESS, QUOTES),
            rule("J23", NO_PARTS, CLIENT, RETURN_DUE, COMPLETED, QUOTES),
            rule("J23", CANCEL, CLIENT, RETURN_DUE, COMPLETED, QUOTES),
            rule("J24", NO_SHOW, CLIENT, RETURN_DUE, AWAITING_CONFIRMATION, QUOTES),
            rule("J24", CLIENT_NOT_AVAILABLE, PROVIDER, RETURN_DUE, AWAITING_CONFIRMATION, QUOTES),
            rule("J24", TIME_IS_UP, SYSTEM, RETURN_DUE, AWAITING_CONFIRMATION, QUOTES),
            // The end
            rule("J25", FINISH, PROVIDER, IN_PROGRESS, AWAITING_CONFIRMATION),
            rule("J25", FINISH, ADMIN, IN_PROGRESS, AWAITING_CONFIRMATION),
            rule("J26", MORE_WORK, CLIENT, AWAITING_CONFIRMATION, IN_PROGRESS, EnumSet.of(HOURLY)),
            rule("J27", CONFIRM, CLIENT, AWAITING_CONFIRMATION, COMPLETED),
            rule("J28", TIME_IS_UP, SYSTEM, AWAITING_CONFIRMATION, COMPLETED),
            rule("J29", DECIDE, ADMIN, AWAITING_CONFIRMATION, COMPLETED),
            rule("J29", DECIDE, ADMIN, AWAITING_CONFIRMATION, CANCELLED),
            rule("J30", REPORT_PROBLEM, CLIENT, INSPECTING, DISPUTED, QUOTES),
            rule("J30", REPORT_PROBLEM, CLIENT, IN_PROGRESS, DISPUTED),
            rule("J30", REPORT_PROBLEM, CLIENT, RETURN_DUE, DISPUTED, QUOTES),
            rule("J30", REPORT_PROBLEM, CLIENT, AWAITING_CONFIRMATION, DISPUTED),
            rule("J30", REPORT_PROBLEM, ADMIN, INSPECTING, DISPUTED, QUOTES),
            rule("J30", REPORT_PROBLEM, ADMIN, IN_PROGRESS, DISPUTED),
            rule("J30", REPORT_PROBLEM, ADMIN, RETURN_DUE, DISPUTED, QUOTES),
            rule("J30", REPORT_PROBLEM, ADMIN, AWAITING_CONFIRMATION, DISPUTED),
            rule("J31", DECIDE, ADMIN, DISPUTED, COMPLETED),
            rule("J31", DECIDE, ADMIN, DISPUTED, CANCELLED),
            stay(null, REVIEW, CLIENT, COMPLETED));

    private JobRules() {}

    private static Rule rule(String id, JobStep step, Role role, JobStatus from, JobStatus to) {
        return rule(id, step, role, from, to, ANY);
    }

    private static Rule rule(String id, JobStep step, Role role, JobStatus from, JobStatus to, Set<PricingType> types) {
        return new Rule(id, step, role, from, to, types);
    }

    private static Rule stay(String id, JobStep step, Role role, JobStatus status) {
        return rule(id, step, role, status, status, ANY);
    }

    private static Rule stay(String id, JobStep step, Role role, JobStatus status, Set<PricingType> types) {
        return rule(id, step, role, status, status, types);
    }

    /** Where this step can lead. Empty when it is not allowed. */
    public static Set<JobStatus> next(JobStatus from, JobStep step, Role role, PricingType type) {
        Set<JobStatus> next = EnumSet.noneOf(JobStatus.class);
        for (Rule rule : ALL) {
            if (rule.from() == from && rule.step() == step && rule.role() == role && rule.types().contains(type)) {
                next.add(rule.to());
            }
        }
        return next;
    }

    /** Wrong role: "not allowed". Right role at the wrong moment: "not possible now". */
    public static void check(JobStatus from, JobStep step, Role role, PricingType type) {
        if (ALL.stream().noneMatch(rule -> rule.step() == step && rule.role() == role)) {
            throw new AccessDeniedException("Not part of this role");
        }
        if (next(from, step, role, type).isEmpty()) {
            throw notNow();
        }
    }

    public static ApiException notNow() {
        return new ApiException(HttpStatus.CONFLICT, "NOT_POSSIBLE_NOW", "This job has moved on. Open it again to see what you can do now.");
    }
}
