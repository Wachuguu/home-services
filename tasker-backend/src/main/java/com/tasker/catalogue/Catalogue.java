package com.tasker.catalogue;

import com.tasker.admin.AdminActions;
import com.tasker.exception.ApiException;
import com.tasker.exception.ResourceNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** What can be booked, where, and at which prices. */
@Service
@Transactional
public class Catalogue {

    public enum PricingType { FIXED, HOURLY, QUOTE }

    /** {@code fromKes} and {@code toKes} are today's real prices, and empty when nobody offers it. */
    public record PublicSize(int id, String name, int expectedHours, Integer fromKes, Integer toKes) {}
    public record Question(int id, String text, List<String> choices) {}
    public record PublicService(int id, String name, String description, String iconName, PricingType pricingType,
                                Integer fromKes, Integer toKes, List<PublicSize> sizes, List<Question> questions) {}

    public record Price(int serviceId, Integer sizeId, int priceKes) {}
    /** One line a provider can put a price on. {@code priceKes} is empty when they have not. */
    public record PriceLine(int serviceId, String service, PricingType pricingType, Integer sizeId, String size,
                            int minKes, int maxKes, Integer priceKes) {}

    public record AdminService(int id, String name, String description, String iconName, PricingType pricingType,
                               Integer minKes, Integer maxKes, boolean visible, List<SizeRange> sizes) {}
    public record SizeRange(Integer id, String name, int minKes, int maxKes, int expectedHours, boolean active) {}
    /** Only what is not null changes. */
    public record ServiceChange(String name, String description, String iconName, PricingType pricingType,
                                Integer minKes, Integer maxKes, Boolean visible, List<SizeRange> sizes) {}
    public record Area(Integer id, String name, double latitude, double longitude, int radiusM, boolean active) {}

    private static final String LINES = """
            SELECT s.id AS service_id, s.name AS service, s.pricing_type, z.id AS size_id, z.name AS size,
                   coalesce(z.min_kes, s.min_kes) AS min_kes, coalesce(z.max_kes, s.max_kes) AS max_kes, p.price_kes
            FROM services s
            LEFT JOIN service_sizes z ON z.service_id = s.id AND z.active AND s.pricing_type = 'FIXED'
            LEFT JOIN provider_prices p ON p.provider_id = ? AND p.service_id = s.id AND p.size_id IS NOT DISTINCT FROM z.id
            WHERE s.visible AND (s.pricing_type <> 'FIXED' OR z.id IS NOT NULL)
            ORDER BY s.id, z.id""";

    private final JdbcClient db;
    private final AdminActions actions;

    public Catalogue(JdbcClient db, AdminActions actions) {
        this.db = db;
        this.actions = actions;
    }

    // ---- everyone

    @Transactional(readOnly = true)
    public List<PublicService> visibleServices() {
        return db.sql("SELECT * FROM services WHERE visible ORDER BY id").query((row, n) -> {
            int id = row.getInt("id");
            List<PublicSize> sizes = "FIXED".equals(row.getString("pricing_type"))
                    ? db.sql("SELECT z.id, z.name, z.expected_hours, min(o.price_kes) AS from_kes, max(o.price_kes) AS to_kes "
                            + "FROM service_sizes z LEFT JOIN offers o ON o.size_id = z.id WHERE z.service_id = ? AND z.active "
                            + "GROUP BY z.id ORDER BY z.id").param(id).query(PublicSize.class).list()
                    : List.of();
            Integer[] range = db.sql("SELECT min(price_kes), max(price_kes) FROM offers WHERE service_id = ?").param(id)
                    .query((r, i) -> new Integer[]{r.getObject(1, Integer.class), r.getObject(2, Integer.class)}).single();
            return new PublicService(id, row.getString("name"), row.getString("description"), row.getString("icon_name"),
                    PricingType.valueOf(row.getString("pricing_type")), range[0], range[1], sizes, questions(id, "FORM"));
        }).list();
    }

    @Transactional(readOnly = true)
    public PublicService visibleService(int id) {
        return visibleServices().stream().filter(service -> service.id() == id).findFirst().orElseThrow(() -> notFound(id));
    }

    public List<Question> questions(int serviceId, String askedBy) {
        return db.sql("SELECT id, text, choices FROM service_questions WHERE active AND asked_by = ? "
                        + "AND (service_id = ? OR service_id IS NULL) ORDER BY id").params(askedBy, serviceId)
                .query((row, n) -> new Question(row.getInt(1), row.getString(2),
                        row.getArray(3) == null ? List.of() : List.of((String[]) row.getArray(3).getArray()))).list();
    }

    public record PublicArea(int id, String name) {}

    /** For clients whose phone gives no location. */
    @Transactional(readOnly = true)
    public List<PublicArea> activeAreas() {
        return db.sql("SELECT id, name FROM areas WHERE active ORDER BY name").query(PublicArea.class).list();
    }

    /** The area of this place. Refuses a place outside the areas we serve, and says where we do work. */
    @Transactional(readOnly = true)
    public int requireServed(double latitude, double longitude) {
        return db.sql("SELECT id FROM areas, (SELECT ST_SetSRID(ST_MakePoint(?, ?), 4326)::geography AS place) p "
                        + "WHERE active AND ST_DWithin(center, place, radius_m) ORDER BY ST_Distance(center, place) LIMIT 1")
                .params(longitude, latitude).query(Integer.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "AREA_NOT_SERVED", "We do not work there yet. We work in: "
                        + String.join(", ", activeAreas().stream().map(PublicArea::name).toList()) + "."));
    }

    @Transactional(readOnly = true)
    public int requireArea(Integer id) {
        return activeAreas().stream().map(PublicArea::id).filter(area -> area.equals(id)).findFirst()
                .orElseThrow(() -> ApiException.invalid("areaId", "Choose your area."));
    }

    @Transactional(readOnly = true)
    public boolean hasSize(int serviceId, int sizeId) {
        return db.sql("SELECT count(*) FROM service_sizes WHERE service_id = ? AND id = ? AND active")
                .params(serviceId, sizeId).query(Integer.class).single() > 0;
    }

    // ---- the provider's prices

    @Transactional(readOnly = true)
    public List<PriceLine> priceLines(UUID providerId) {
        return db.sql(LINES).param(providerId).query(PriceLine.class).list();
    }

    /** Replaces all of this provider's prices, or changes nothing when one of them is not allowed. */
    public void savePrices(UUID providerId, List<Price> prices) {
        List<PriceLine> lines = priceLines(providerId);
        Set<List<Integer>> seen = new HashSet<>();
        for (Price price : prices) {
            PriceLine line = lines.stream()
                    .filter(l -> l.serviceId() == price.serviceId() && java.util.Objects.equals(l.sizeId(), price.sizeId()))
                    .findFirst().orElseThrow(() -> ApiException.invalid("prices", "Choose a service and size from the list."));
            if (price.priceKes() < line.minKes() || price.priceKes() > line.maxKes()) {
                throw ApiException.invalid("prices", "%s: choose a price from KES %s to KES %s.".formatted(
                        line.size() == null ? line.service() : line.service() + ", " + line.size(),
                        thousands(line.minKes()), thousands(line.maxKes())));
            }
            if (!seen.add(java.util.Arrays.asList(price.serviceId(), price.sizeId()))) {
                throw ApiException.invalid("prices", "Give each service and size one price.");
            }
        }
        db.sql("SELECT id FROM users WHERE id = ? FOR UPDATE").param(providerId).query(UUID.class).single();
        db.sql("DELETE FROM provider_prices WHERE provider_id = ?").param(providerId).update();
        for (Price price : prices) {
            db.sql("INSERT INTO provider_prices (provider_id, service_id, size_id, price_kes) VALUES (?, ?, ?, ?)")
                    .params(providerId, price.serviceId(), price.sizeId(), price.priceKes()).update();
        }
    }

    /** Switched off: not listed. Booked jobs do not change (PROV-02). */
    public void setAvailable(UUID providerId, boolean available) {
        db.sql("UPDATE users SET is_available = ? WHERE id = ?").params(available, providerId).update();
    }

    // ---- the admin

    @Transactional(readOnly = true)
    public List<AdminService> allServices() {
        return db.sql("SELECT * FROM services ORDER BY id").query((row, n) -> new AdminService(row.getInt("id"),
                row.getString("name"), row.getString("description"), row.getString("icon_name"),
                PricingType.valueOf(row.getString("pricing_type")), row.getObject("min_kes", Integer.class),
                row.getObject("max_kes", Integer.class), row.getBoolean("visible"),
                db.sql("SELECT id, name, min_kes, max_kes, expected_hours, active FROM service_sizes WHERE service_id = ? ORDER BY id")
                        .param(row.getInt("id")).query(SizeRange.class).list())).list();
    }

    /** A new service starts hidden. */
    public int addService(UUID adminId, ServiceChange service, String reason) {
        if (blank(service.name()) || blank(service.description()) || blank(service.iconName()) || service.pricingType() == null) {
            throw ApiException.invalid("name", "Give a name, description, icon and pricing type.");
        }
        int id = db.sql("INSERT INTO services (name, description, icon_name, pricing_type, visible) VALUES (?, ?, ?, ?, false) RETURNING id")
                .params(service.name(), service.description(), service.iconName(), service.pricingType().name())
                .query(Integer.class).single();
        apply(id, service);
        record(adminId, "ADD_SERVICE", id, service, reason);
        return id;
    }

    public void changeService(UUID adminId, int id, ServiceChange change, String reason) {
        AdminService now = db.sql("SELECT id FROM services WHERE id = ? FOR UPDATE").param(id).query(Integer.class).optional()
                .flatMap(found -> allServices().stream().filter(s -> s.id() == id).findFirst()).orElseThrow(() -> notFound(id));
        if (change.pricingType() != null && change.pricingType() != now.pricingType() && now.visible()) {
            throw new ApiException(HttpStatus.CONFLICT, "NOT_POSSIBLE_NOW", "Hide the service before changing how it is priced.");
        }
        apply(id, change);
        record(adminId, "CHANGE_SERVICE", id, change, reason);
    }

    private void apply(int id, ServiceChange change) {
        db.sql("UPDATE services SET name = coalesce(?, name), description = coalesce(?, description), icon_name = coalesce(?, icon_name), "
                        + "pricing_type = coalesce(?, pricing_type), min_kes = coalesce(?, min_kes), max_kes = coalesce(?, max_kes) WHERE id = ?")
                .params(change.name(), change.description(), change.iconName(),
                        change.pricingType() == null ? null : change.pricingType().name(), change.minKes(), change.maxKes(), id).update();
        for (SizeRange size : change.sizes() == null ? List.<SizeRange>of() : change.sizes()) {
            if (blank(size.name()) || size.minKes() < 1 || size.maxKes() < size.minKes() || size.expectedHours() < 1 || size.expectedHours() > 12) {
                throw ApiException.invalid("sizes", "Each size needs a name, a price range above 0 and 1 to 12 expected hours.");
            }
            int saved = size.id() == null
                    ? db.sql("INSERT INTO service_sizes (service_id, name, min_kes, max_kes, expected_hours, active) VALUES (?, ?, ?, ?, ?, ?)")
                        .params(id, size.name(), size.minKes(), size.maxKes(), size.expectedHours(), size.active()).update()
                    : db.sql("UPDATE service_sizes SET name = ?, min_kes = ?, max_kes = ?, expected_hours = ?, active = ? WHERE id = ? AND service_id = ?")
                        .params(size.name(), size.minKes(), size.maxKes(), size.expectedHours(), size.active(), size.id(), id).update();
            if (saved != 1) {
                throw ApiException.invalid("sizes", "This size does not belong to this service.");
            }
        }
        if (change.visible() != null) {
            db.sql("UPDATE services SET visible = ? WHERE id = ?").params(change.visible(), id).update();
        }
        boolean broken = db.sql("SELECT count(*) FROM services s WHERE id = ? AND (min_kes < 1 OR max_kes < min_kes OR (visible AND CASE "
                        + "WHEN pricing_type = 'FIXED' THEN NOT EXISTS (SELECT 1 FROM service_sizes WHERE service_id = s.id AND active) "
                        + "ELSE min_kes IS NULL OR max_kes IS NULL END))").param(id).query(Integer.class).single() > 0;
        if (broken) {
            throw ApiException.invalid("visible", "A visible service needs a price range, or at least one size with one.");
        }
    }

    @Transactional(readOnly = true)
    public List<Area> areas() {
        return db.sql("SELECT id, name, ST_Y(center::geometry) AS latitude, ST_X(center::geometry) AS longitude, radius_m, active "
                + "FROM areas ORDER BY name").query(Area.class).list();
    }

    /** Adds an area, or changes the one with the same name. */
    public void saveArea(UUID adminId, Area area, String reason) {
        int id = db.sql("INSERT INTO areas (name, center, radius_m, active) VALUES (?, ST_SetSRID(ST_MakePoint(?, ?), 4326)::geography, ?, ?) "
                        + "ON CONFLICT (name) DO UPDATE SET center = excluded.center, radius_m = excluded.radius_m, active = excluded.active RETURNING id")
                .params(area.name().trim(), area.longitude(), area.latitude(), area.radiusM(), area.active()).query(Integer.class).single();
        record(adminId, "SAVE_AREA", id, area, reason);
    }

    // ---- helpers

    /** Records point at a UUID, so a service or area number becomes 00000000-...-number. */
    private void record(UUID adminId, String action, int id, Object change, String reason) {
        actions.record(adminId, action, new UUID(0, id), reason + " | " + change);
    }

    private static boolean blank(String text) {
        return text == null || text.isBlank();
    }

    public static String thousands(int kes) {
        return String.format(Locale.ENGLISH, "%,d", kes);
    }

    private static ResourceNotFoundException notFound(int id) {
        return new ResourceNotFoundException("ServiceCategory", "id", id);
    }
}
