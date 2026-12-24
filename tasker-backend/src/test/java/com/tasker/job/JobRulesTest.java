package com.tasker.job;

import com.tasker.catalogue.Catalogue.PricingType;
import com.tasker.exception.ApiException;
import com.tasker.job.JobRules.Role;
import com.tasker.model.JobStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.security.access.AccessDeniedException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static com.tasker.job.JobRules.Role.*;
import static com.tasker.model.JobStatus.*;
import static org.assertj.core.api.Assertions.*;

/** SYS-02: steps happen in order. docs/FLOWS.md is the reference, so this test reads its table. */
class JobRulesTest {

    /** Who may take each step, from docs/FLOWS.md and docs/API.md, section 3. */
    private static final Map<JobStep, Set<Role>> WHO = new EnumMap<>(JobStep.class);
    static {
        for (JobStep step : List.of(JobStep.CHOOSE_PROVIDER, JobStep.WITHDRAW_REQUEST, JobStep.ANSWER_QUESTION, JobStep.PAY,
                JobStep.NO_SHOW, JobStep.DECLINE_QUOTE, JobStep.NO_PARTS, JobStep.MORE_WORK, JobStep.CONFIRM, JobStep.REVIEW, JobStep.TICK_SHOPPING_LIST)) {
            WHO.put(step, Set.of(CLIENT));
        }
        for (JobStep step : List.of(JobStep.ASK_QUESTION, JobStep.ACCEPT, JobStep.DECLINE)) WHO.put(step, Set.of(ASKED));
        for (JobStep step : List.of(JobStep.WITHDRAW, JobStep.SET_OFF, JobStep.CLIENT_NOT_AVAILABLE, JobStep.SEND_QUOTE,
                JobStep.LEAVE_WITHOUT_QUOTE, JobStep.REPORT_REQUEST, JobStep.WRITE_SHOPPING_LIST)) {
            WHO.put(step, Set.of(PROVIDER));
        }
        for (JobStep step : List.of(JobStep.SEND_CHANGE, JobStep.ANSWER_CHANGE, JobStep.PROPOSE_RETURN, JobStep.AGREE_RETURN)) {
            WHO.put(step, Set.of(CLIENT, PROVIDER));
        }
        for (JobStep step : List.of(JobStep.ARRIVE, JobStep.FINISH)) WHO.put(step, Set.of(PROVIDER, ADMIN));
        WHO.put(JobStep.REPORT_PROBLEM, Set.of(CLIENT, ADMIN));
        WHO.put(JobStep.CANCEL, Set.of(CLIENT, ADMIN));
        WHO.put(JobStep.DECIDE, Set.of(ADMIN));
        for (JobStep step : List.of(JobStep.PAYMENT_CONFIRMED, JobStep.TIME_IS_UP)) WHO.put(step, Set.of(SYSTEM));
    }

    @Test
    void theRulesAreExactlyTheTableInTheDocument() throws Exception {
        Map<String, List<Set<JobStatus>>> document = new TreeMap<>();
        for (String line : Files.readAllLines(Path.of("../docs/FLOWS.md"))) {
            String[] cell = line.split("\\|");
            if (line.matches("\\| J\\d+ \\|.*") && !cell[1].trim().equals("J1")) {
                Set<JobStatus> from = statuses(cell[2]);
                document.put(cell[1].trim(), List.of(from, cell[3].trim().equals("same") ? from : statuses(cell[3])));
            }
        }
        assertThat(document).hasSize(33);

        Map<String, List<Set<JobStatus>>> code = new TreeMap<>();
        for (JobRules.Rule rule : JobRules.ALL) {
            if (rule.id() == null) {
                assertThat(rule.to()).as("%s is not in the table, so it must not change the status", rule.step()).isEqualTo(rule.from());
                continue;
            }
            List<Set<JobStatus>> row = code.computeIfAbsent(rule.id(), id -> List.of(EnumSet.noneOf(JobStatus.class), EnumSet.noneOf(JobStatus.class)));
            row.get(0).add(rule.from());
            row.get(1).add(rule.to());
        }
        assertThat(code).isEqualTo(document);
    }

    @Test
    void everyStepBelongsToTheRightRoles() {
        Map<JobStep, Set<Role>> code = JobRules.ALL.stream().collect(Collectors.groupingBy(JobRules.Rule::step,
                () -> new EnumMap<>(JobStep.class), Collectors.mapping(JobRules.Rule::role, Collectors.toSet())));
        assertThat(code).isEqualTo(WHO);
    }

    /** All mixes: 11 statuses x every step x 5 roles x 3 kinds of price. */
    @Test
    void everyMixIsAnsweredTheSameWayEverywhere() {
        int allowed = 0, mixes = 0;
        for (JobStatus from : JobStatus.values()) for (JobStep step : JobStep.values())
            for (Role role : Role.values()) for (PricingType type : PricingType.values()) {
                mixes++;
                Set<JobStatus> next = JobRules.next(from, step, role, type);
                Throwable refused = catchThrowable(() -> JobRules.check(from, step, role, type));
                if (!WHO.getOrDefault(step, Set.of()).contains(role)) {
                    assertThat(next).isEmpty();
                    assertThat(refused).as("%s by %s", step, role).isInstanceOf(AccessDeniedException.class);
                } else if (next.isEmpty()) {
                    assertThat(refused).as("%s from %s", step, from).isInstanceOfSatisfying(ApiException.class,
                            e -> assertThat(e.status().value()).isEqualTo(409));
                } else {
                    allowed++;
                    assertThat(refused).as("%s from %s", step, from).isNull();
                }
            }
        assertThat(mixes).isEqualTo(11 * JobStep.values().length * 5 * 3);
        assertThat(allowed).isPositive().isLessThan(mixes / 10);
    }

    /** The mistakes that would cost someone money or safety, written out one by one. */
    @ParameterizedTest(name = "{1} cannot {2} a {3} job that is {0}")
    @CsvSource({
            "REQUESTED, PROVIDER, ARRIVE, FIXED", "ACCEPTED, PROVIDER, ARRIVE, FIXED", "ACCEPTED, PROVIDER, SET_OFF, FIXED",
            "ACCEPTED, PROVIDER, FINISH, FIXED", "BOOKED, PROVIDER, FINISH, HOURLY", "BOOKED, CLIENT, CONFIRM, FIXED",
            "REQUESTED, CLIENT, PAY, FIXED", "COMPLETED, CLIENT, CANCEL, FIXED", "CANCELLED, CLIENT, PAY, FIXED",
            "COMPLETED, CLIENT, REPORT_PROBLEM, FIXED", "DISPUTED, SYSTEM, TIME_IS_UP, FIXED", "DISPUTED, CLIENT, CONFIRM, FIXED",
            "AWAITING_CONFIRMATION, CLIENT, MORE_WORK, FIXED", "AWAITING_CONFIRMATION, CLIENT, CANCEL, FIXED",
            "INSPECTING, CLIENT, CANCEL, QUOTE", "IN_PROGRESS, CLIENT, CANCEL, HOURLY", "IN_PROGRESS, CLIENT, CANCEL, QUOTE",
            "BOOKED, PROVIDER, SEND_QUOTE, QUOTE", "IN_PROGRESS, CLIENT, AGREE_RETURN, FIXED", "IN_PROGRESS, CLIENT, PROPOSE_RETURN, QUOTE"})
    void theseAreRefused(JobStatus from, Role role, JobStep step, PricingType type) {
        assertThat(JobRules.next(from, step, role, type)).isEmpty();
    }

    @ParameterizedTest(name = "{0}: {1} {2} on a {3} job leads to {4}")
    @CsvSource({
            "ON_THE_WAY, PROVIDER, ARRIVE, FIXED, IN_PROGRESS", "ON_THE_WAY, PROVIDER, ARRIVE, QUOTE, INSPECTING",
            "RETURN_DUE, PROVIDER, ARRIVE, QUOTE, IN_PROGRESS", "ACCEPTED, SYSTEM, PAYMENT_CONFIRMED, FIXED, BOOKED",
            "INSPECTING, SYSTEM, PAYMENT_CONFIRMED, QUOTE, IN_PROGRESS", "RETURN_DUE, CLIENT, CANCEL, QUOTE, COMPLETED",
            "IN_PROGRESS, CLIENT, CANCEL, FIXED, CANCELLED", "AWAITING_CONFIRMATION, CLIENT, MORE_WORK, HOURLY, IN_PROGRESS"})
    void theseLeadToOnePlace(JobStatus from, Role role, JobStep step, PricingType type, JobStatus to) {
        assertThat(JobRules.next(from, step, role, type)).containsExactly(to);
    }

    private static Set<JobStatus> statuses(String cell) {
        return Pattern.compile("[A-Z_]{4,}").matcher(cell).results().map(m -> JobStatus.valueOf(m.group()))
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(JobStatus.class)));
    }
}
