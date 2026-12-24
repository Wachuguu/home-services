package com.tasker.catalogue;

import com.tasker.catalogue.Catalogue.*;
import com.tasker.security.UserPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** Services for everyone, prices for providers, and the catalogue for admins. */
@RestController
@RequestMapping("/api/v1")
public class CatalogueController {

    record PriceBody(@NotNull Integer serviceId, Integer sizeId, @NotNull @Min(value = 1, message = "Enter your price.") Integer priceKes) {}
    record Prices(@NotNull @Size(max = 100) List<@Valid @NotNull PriceBody> prices) {}
    record ServiceBody(@Size(max = 100) String name, @Size(max = 500) String description, @Size(max = 50) String iconName,
                       PricingType pricingType, @Min(1) @Max(1_000_000) Integer minKes, @Min(1) @Max(1_000_000) Integer maxKes,
                       Boolean visible, @Size(max = 30) List<@NotNull SizeRange> sizes,
                       @NotBlank(message = "Write the reason.") @Size(max = 500) String reason) {
        ServiceChange change() {
            return new ServiceChange(name, description, iconName, pricingType, minKes, maxKes, visible, sizes);
        }
    }
    record Availability(@NotNull Boolean isAvailable) {}
    record SettingBody(@NotBlank String key, @NotNull Integer value,
                       @NotBlank(message = "Write the reason.") @Size(max = 500) String reason) {}
    record AreaBody(@NotBlank @Size(max = 80) String name, @NotNull @Min(-5) @Max(6) Double latitude,
                    @NotNull @Min(33) @Max(42) Double longitude, @NotNull @Min(500) @Max(50000) Integer radiusM,
                    @NotNull Boolean active, @NotBlank(message = "Write the reason.") @Size(max = 500) String reason) {}

    private final Catalogue catalogue;
    private final Settings settings;
    private final String supportPhone;

    public CatalogueController(Catalogue catalogue, Settings settings,
                               @org.springframework.beans.factory.annotation.Value("${app.support-phone:}") String supportPhone) {
        this.supportPhone = supportPhone;
        this.catalogue = catalogue;
        this.settings = settings;
    }

    @GetMapping("/services")
    List<PublicService> services() {
        return catalogue.visibleServices();
    }

    @GetMapping("/services/{id}")
    PublicService service(@PathVariable int id) {
        return catalogue.visibleService(id);
    }

    /** The number for help, also without an account. */
    @GetMapping("/support")
    java.util.Map<String, String> support() {
        return java.util.Map.of("phone", supportPhone);
    }

    @GetMapping("/areas")
    List<PublicArea> servedAreas() {
        return catalogue.activeAreas();
    }

    @GetMapping("/me/prices")
    @PreAuthorize("hasRole('PROVIDER')")
    List<PriceLine> myPrices(@AuthenticationPrincipal UserPrincipal person) {
        return catalogue.priceLines(person.getId());
    }

    @PutMapping("/me/prices")
    @PreAuthorize("hasRole('PROVIDER')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void saveMyPrices(@AuthenticationPrincipal UserPrincipal person, @RequestBody @Valid Prices body) {
        catalogue.savePrices(person.getId(),
                body.prices().stream().map(p -> new Price(p.serviceId(), p.sizeId(), p.priceKes())).toList());
    }

    @PutMapping("/me/availability")
    @PreAuthorize("hasRole('PROVIDER')")
    Availability setAvailable(@AuthenticationPrincipal UserPrincipal person, @RequestBody @Valid Availability body) {
        catalogue.setAvailable(person.getId(), body.isAvailable());
        return body;
    }

    // Only admins reach /admin (see SecurityConfig).

    @GetMapping("/admin/services")
    List<AdminService> allServices() {
        return catalogue.allServices();
    }

    @PostMapping("/admin/services")
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, Integer> addService(@AuthenticationPrincipal UserPrincipal admin, @RequestBody @Valid ServiceBody body) {
        return Map.of("id", catalogue.addService(admin.getId(), body.change(), body.reason()));
    }

    @PatchMapping("/admin/services/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void changeService(@AuthenticationPrincipal UserPrincipal admin, @PathVariable int id, @RequestBody @Valid ServiceBody body) {
        catalogue.changeService(admin.getId(), id, body.change(), body.reason());
    }

    @GetMapping("/admin/settings")
    List<Settings.Setting> settings() {
        return settings.all();
    }

    @PatchMapping("/admin/settings")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void changeSetting(@AuthenticationPrincipal UserPrincipal admin, @RequestBody @Valid SettingBody body) {
        settings.change(admin.getId(), body.key(), body.value(), body.reason());
    }

    @GetMapping("/admin/areas")
    List<Area> areas() {
        return catalogue.areas();
    }

    @PutMapping("/admin/areas")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void saveArea(@AuthenticationPrincipal UserPrincipal admin, @RequestBody @Valid AreaBody body) {
        catalogue.saveArea(admin.getId(), new Area(null, body.name(), body.latitude(), body.longitude(), body.radiusM(), body.active()), body.reason());
    }
}
