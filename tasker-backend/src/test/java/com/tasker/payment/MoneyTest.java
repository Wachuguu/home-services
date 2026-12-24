package com.tasker.payment;

import com.tasker.catalogue.Catalogue.PricingType;
import com.tasker.payment.Money.Split;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import static com.tasker.catalogue.Catalogue.PricingType.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** PAY-06: the examples are read from docs/FLOWS.md, section 10, so the code and the document cannot differ. */
class MoneyTest {

    record Example(String name, int paid, int refund, int commission, int provider) {
        @Override public String toString() { return name; }
    }

    static List<Example> examples() throws Exception {
        try (Stream<String> lines = Files.lines(Path.of("../docs/FLOWS.md"))) {
            return lines.dropWhile(line -> !line.startsWith("## 10.")).takeWhile(line -> !line.startsWith("## 11."))
                    .filter(line -> line.startsWith("| ") && !line.startsWith("| Example"))
                    .map(line -> line.split("\\|"))
                    .map(c -> new Example(c[1].trim(), kes(c[2]), kes(c[3]), kes(c[4]), kes(c[5]))).toList();
        }
    }

    private static int kes(String cell) {
        return Arrays.stream(cell.replace(",", "").split("\\+")).mapToInt(part -> Integer.parseInt(part.trim())).sum();
    }

    @Test
    void allFourteenExamplesAreRead() throws Exception {
        assertThat(examples()).hasSize(14);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("examples")
    void everyExampleGivesExactlyTheseNumbers(Example e) {
        PricingType type = e.name().toLowerCase().matches(".*(quote|labour).*") ? QUOTE : e.name().startsWith("Hourly") ? HOURLY : FIXED;
        int refund = e.refund();
        if (e.name().startsWith("Late cancel")) {
            int fee = Money.lateCancelFee(type, e.paid(), 300, 30);
            assertThat(e.paid() - fee).as("the late fee").isEqualTo(refund);
            assertThat(Money.lateCancel(e.paid(), fee)).isEqualTo(new Split(refund, e.commission(), e.provider()));
        } else {
            assertThat(Money.split(type, e.paid(), refund, 10, 500)).isEqualTo(new Split(refund, e.commission(), e.provider()));
        }
    }

    @Test
    void nothingIsLostForAnyRefundAndRate() {
        for (int percent = 0; percent <= 20; percent++) {
            for (int refund = 0; refund <= 2503; refund++) {
                Split split = Money.split(FIXED, 2503, refund, percent, 0);
                assertThat(split.refund() + split.commission() + split.provider()).isEqualTo(2503);
                assertThat(split.commission()).isBetween(0, (2503 - refund) * percent / 100);
            }
        }
    }

    @Test
    void impossibleRefundsAreRefused() {
        assertThatThrownBy(() -> Money.split(FIXED, 2500, 2501, 10, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Money.split(FIXED, 2500, -1, 10, 0)).isInstanceOf(IllegalArgumentException.class);
    }
}
