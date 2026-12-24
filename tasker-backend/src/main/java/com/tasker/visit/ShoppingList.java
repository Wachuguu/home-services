package com.tasker.visit;

import com.tasker.exception.ApiException;
import com.tasker.exception.ResourceNotFoundException;
import com.tasker.job.JobAccess;
import com.tasker.job.JobAccess.Opened;
import com.tasker.job.JobMessages;
import com.tasker.job.JobRules.Role;
import com.tasker.job.JobStep;
import com.tasker.security.UserPrincipal;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** What the client buys before the visit (A-05). No prices and no total, and nothing here can create a charge. */
@Service
@Transactional
public class ShoppingList {

    /** Always shown, so nobody pays the provider for materials without knowing the risk. */
    static final String WARNING = "Pay the shop directly. Cash you give the provider for materials is not protected.";
    private static final int MOST = 30;

    public record ListView(String warning, List<Item> items) {}
    public record Item(UUID id, String name, String quantity, boolean bought) {}
    public record Line(String name, String quantity) {}

    private final JobAccess access;
    private final JobMessages messages;
    private final JdbcClient db;

    ShoppingList(JobAccess access, JobMessages messages, JdbcClient db) {
        this.access = access;
        this.messages = messages;
        this.db = db;
    }

    @Transactional(readOnly = true)
    public ListView get(UUID jobId, UserPrincipal person) {
        if (access.view(jobId, person).role() == Role.ASKED) {
            throw new AccessDeniedException("Not part of this role");
        }
        return list(jobId);
    }

    /** Replaces the list. A line that stays the same stays ticked. */
    public ListView write(UUID jobId, UserPrincipal person, List<Line> lines) {
        Opened opened = access.lock(jobId, person, JobStep.WRITE_SHOPPING_LIST);
        if (lines.size() > MOST) {
            throw ApiException.invalid("items", "Use at most " + MOST + " lines.");
        }
        List<Item> before = list(jobId).items();
        List<Line> now = lines.stream().map(line -> new Line(line.name().strip(), line.quantity().strip())).distinct().toList();
        if (before.stream().map(item -> new Line(item.name(), item.quantity())).toList().equals(now)) {
            return list(jobId); // the same tap again
        }
        Set<Line> bought = before.stream().filter(Item::bought).map(item -> new Line(item.name(), item.quantity())).collect(Collectors.toSet());
        db.sql("DELETE FROM shopping_items WHERE job_id = ?").param(jobId).update();
        for (int i = 0; i < now.size(); i++) {
            Line line = now.get(i);
            db.sql("INSERT INTO shopping_items (job_id, position, name, quantity, bought) VALUES (?, ?, ?, ?, ?)")
                    .params(jobId, i, line.name(), line.quantity(), bought.contains(line)).update();
        }
        if (!now.isEmpty()) {
            messages.push(opened.job().getClient(), jobId, "Shopping list", JobMessages.firstName(opened.job().getProvider())
                    + " wrote what to buy for the job. " + WARNING);
        }
        return list(jobId);
    }

    public ListView tick(UUID jobId, UserPrincipal person, UUID itemId, boolean bought) {
        access.lock(jobId, person, JobStep.TICK_SHOPPING_LIST);
        if (db.sql("UPDATE shopping_items SET bought = ? WHERE id = ? AND job_id = ?").params(bought, itemId, jobId).update() == 0) {
            throw new ResourceNotFoundException("Item", "id", itemId);
        }
        return list(jobId);
    }

    private ListView list(UUID jobId) {
        return new ListView(WARNING, db.sql("SELECT id, name, quantity, bought FROM shopping_items WHERE job_id = ? ORDER BY position").param(jobId)
                .query(Item.class).list());
    }
}
