package com.tasker.demo;

import com.tasker.account.AccountService;
import com.tasker.account.Sessions;
import com.tasker.model.User;
import com.tasker.model.UserRole;
import com.tasker.repository.UserRepository;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.UUID;

/** A new made-up account for each visitor. It has no password, so nobody can log in to it from anywhere else. */
@Component
@Profile("demo")
public class DemoVisitors {

    private static final String[] FIRST = {"Wanjiku", "Otieno", "Chebet", "Mutiso", "Zawadi", "Baraka", "Nafula", "Kamau"};
    private static final String[] LAST = {"Test", "Sample", "Example", "Demo"};

    private final SecureRandom random = new SecureRandom();
    private final JdbcClient db;
    private final Sessions sessions;
    private final UserRepository users;
    private final Clock clock;

    DemoVisitors(JdbcClient db, Sessions sessions, UserRepository users, Clock clock) {
        this.db = db;
        this.sessions = sessions;
        this.users = users;
        this.clock = clock;
    }

    @Transactional
    public AccountService.Login start(boolean worker) {
        Timestamp now = Timestamp.from(clock.instant());
        String name = FIRST[random.nextInt(FIRST.length)] + " " + LAST[random.nextInt(LAST.length)];
        // A worker is checked already, because the demo takes no ID photos. A client confirms the number at the first booking, as usual.
        UUID id = db.sql("INSERT INTO users (password_hash, full_name, phone_number, role, location, is_available, approved_at, phone_verified_at) "
                        + "VALUES ('!', :name, :phone, :role, ST_SetSRID(ST_MakePoint(36.763, -1.396), 4326)::geography, true, :checked, :checked) RETURNING id")
                .param("name", name).param("phone", freePhone()).param("role", (worker ? UserRole.PROVIDER : UserRole.CLIENT).name())
                .param("checked", worker ? now : null, java.sql.Types.TIMESTAMP).query(UUID.class).single();
        db.sql("INSERT INTO demo_visitors (user_id) VALUES (?)").param(id).update();
        if (worker) {
            db.sql("INSERT INTO provider_prices (provider_id, service_id, size_id, price_kes) SELECT ?, service_id, size_id, min(price_kes) FROM offers GROUP BY 2, 3")
                    .param(id).update();
        }
        User person = users.findById(id).orElseThrow();
        return new AccountService.Login(person, sessions.start(id), null);
    }

    /** 0199 is not used in Kenya, so these are nobody's numbers. Endings from 90 make the pretend M-Pesa fail. */
    private String freePhone() {
        while (true) {
            String phone = "+254199%04d%02d".formatted(1 + random.nextInt(9999), random.nextInt(90));
            if (db.sql("SELECT count(*) FROM users WHERE phone_number = ?").param(phone).query(Integer.class).single() == 0) return phone;
        }
    }
}
