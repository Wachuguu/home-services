package com.tasker.provider;

import com.tasker.catalogue.Catalogue.Price;
import com.tasker.provider.ProviderApplications.FileKind;
import com.tasker.provider.ProviderApplications.Mine;
import com.tasker.provider.ProviderApplications.Referee;
import com.tasker.security.UserPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;

/** The provider's own application. */
@RestController
@RequestMapping("/api/v1/me/application")
@PreAuthorize("hasRole('PROVIDER')")
public class ApplicationController {

    record OfferBody(@NotNull Integer serviceId, Integer sizeId,
                     @NotNull @Min(value = 1, message = "Enter your price.") @Max(1_000_000) Integer priceKes) {}

    record RefereeBody(@NotBlank(message = "Enter a name.") @Size(max = 100) String name,
                       @NotBlank(message = "Enter a phone number.") String phoneNumber) {}

    record Application(@NotEmpty(message = "Choose at least one service.") @Size(max = 20) List<@Valid @NotNull OfferBody> services,
                       @NotEmpty(message = "Add two people we can call.") @Size(max = 2) List<@Valid @NotNull RefereeBody> referees) {}

    private final ProviderApplications applications;

    public ApplicationController(ProviderApplications applications) {
        this.applications = applications;
    }

    @GetMapping
    Mine mine(@AuthenticationPrincipal UserPrincipal person) {
        return applications.mine(person.getId());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    void submit(@AuthenticationPrincipal UserPrincipal person, @RequestBody @Valid Application body) {
        applications.submit(person.getId(),
                body.services().stream().map(offer -> new Price(offer.serviceId(), offer.sizeId(), offer.priceKes())).toList(),
                body.referees().stream().map(referee -> new Referee(referee.name(), referee.phoneNumber())).toList());
    }

    @PostMapping("/files")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void savePhoto(@AuthenticationPrincipal UserPrincipal person, @RequestParam FileKind kind,
                   @RequestParam MultipartFile file) throws IOException {
        applications.savePhoto(person.getId(), kind, file.getBytes());
    }
}
