package com.tasker.job;

import org.springframework.web.multipart.MultipartFile;
import org.springframework.http.ResponseEntity;
import org.springframework.http.MediaType;
import org.springframework.http.CacheControl;
import java.util.Map;
import java.io.IOException;
import com.tasker.job.Bookings.Change;
import com.tasker.job.Bookings.GivenAnswer;
import com.tasker.job.Bookings.Request;
import com.tasker.job.JobViews.Choice;
import com.tasker.job.JobViews.View;
import com.tasker.security.UserPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Booking. Who may do what is decided in JobAccess and JobRules, not here. */
@RestController
@RequestMapping("/api/v1")
public class JobController {

    record AnswerBody(@NotNull Integer questionId, @NotBlank(message = "Please answer every question.") @Size(max = 300) String answer) {}
    record RequestBodyOf(@NotNull Integer serviceId, Integer sizeId, Integer hours,
                         @Min(-90) @Max(90) Double latitude, @Min(-180) @Max(180) Double longitude, Integer areaId,
                         @NotBlank(message = "Write your estate.") @Size(max = 120) String estate,
                         @NotBlank(message = "Write a landmark, so the provider finds you.") @Size(max = 200) String landmark,
                         @Size(max = 1000, message = "Use at most 1,000 letters.") String description,
                         @NotNull(message = "Choose a time.") Instant startsAt, @Size(max = 20) List<@Valid @NotNull AnswerBody> answers) {}
    record ChangeBody(Integer sizeId, Instant startsAt, @Size(max = 1000) String description,
                      @Size(min = 1, max = 120) String estate, @Size(min = 1, max = 200) String landmark) {}
    record ChooseBody(@NotNull UUID providerId, @NotNull Integer shownPrice) {}
    record AskBody(@NotNull(message = "Choose a question from the list.") Integer questionId) {}
    record ReplyBody(@NotBlank(message = "Write or choose an answer.") @Size(max = 300) String answer) {}

    private final Bookings bookings;
    private final JobPhotos photos;
    private final JobContact contact;

    JobController(Bookings bookings, JobPhotos photos, JobContact contact) {
        this.contact = contact;
        this.photos = photos;
        this.bookings = bookings;
    }

    @PostMapping("/jobs")
    @PreAuthorize("hasRole('CLIENT')")
    @ResponseStatus(HttpStatus.CREATED)
    View request(@AuthenticationPrincipal UserPrincipal person, @RequestHeader("Idempotency-Key") String key,
                 @RequestBody @Valid RequestBodyOf body) {
        if (key.isBlank() || key.length() > 100) {
            throw com.tasker.exception.ApiException.invalid("Idempotency-Key", "The app sent something we could not read. Please update the app and try again.");
        }
        return bookings.request(person, key, new Request(body.serviceId(), body.sizeId(), body.hours(), body.latitude(), body.longitude(),
                body.areaId(), body.estate(), body.landmark(), body.description(), body.startsAt(),
                body.answers() == null ? List.of() : body.answers().stream().map(a -> new GivenAnswer(a.questionId(), a.answer())).toList()));
    }

    @GetMapping("/jobs")
    List<View> mine(@AuthenticationPrincipal UserPrincipal person) {
        return bookings.mine(person);
    }

    @GetMapping("/me/requests")
    @PreAuthorize("hasRole('PROVIDER')")
    List<View> requests(@AuthenticationPrincipal UserPrincipal person) {
        return bookings.requests(person);
    }

    @GetMapping("/jobs/{id}")
    View get(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal person) {
        return bookings.get(id, person);
    }

    @GetMapping("/jobs/{id}/contact")
    JobContact.Contact contact(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal person) {
        return contact.open(id, person);
    }

    @PatchMapping("/jobs/{id}")
    View change(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal person, @RequestBody @Valid ChangeBody body) {
        return bookings.change(id, person, new Change(body.sizeId(), body.startsAt(), body.description(), body.estate(), body.landmark()));
    }

    @PostMapping("/jobs/{id}/photos")
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, UUID> addPhoto(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal person, @RequestParam MultipartFile file) throws IOException {
        return Map.of("id", photos.add(id, person, file.getBytes()));
    }

    @GetMapping("/jobs/{id}/photos/{photo}")
    ResponseEntity<byte[]> photo(@PathVariable UUID id, @PathVariable UUID photo, @AuthenticationPrincipal UserPrincipal person) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.IMAGE_JPEG).body(photos.open(id, person, photo));
    }

    @DeleteMapping("/jobs/{id}/photos/{photo}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removePhoto(@PathVariable UUID id, @PathVariable UUID photo, @AuthenticationPrincipal UserPrincipal person) {
        photos.remove(id, person, photo);
    }

    @GetMapping("/jobs/{id}/providers")
    List<Choice> providers(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal person,
                           @RequestParam(required = false) Integer maxPrice, @RequestParam(defaultValue = "PRICE") JobViews.Sort sort) {
        return bookings.choices(id, person, maxPrice, sort);
    }

    @PostMapping("/jobs/{id}/invitations")
    View choose(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal person, @RequestBody @Valid ChooseBody body) {
        return bookings.choose(id, person, body.providerId(), body.shownPrice());
    }

    @DeleteMapping("/jobs/{id}/invitations/current")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void withdrawRequest(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal person) {
        bookings.withdrawRequest(id, person);
    }

    @PostMapping("/jobs/{id}/accept")
    View accept(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal person) {
        return bookings.accept(id, person);
    }

    @PostMapping("/jobs/{id}/decline")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void decline(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal person) {
        bookings.decline(id, person);
    }

    @PostMapping("/jobs/{id}/withdraw")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void withdraw(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal person) {
        bookings.withdraw(id, person);
    }

    @PostMapping("/jobs/{id}/cancel")
    View cancel(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal person) {
        return bookings.cancel(id, person);
    }

    @PostMapping("/jobs/{id}/questions")
    View ask(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal person, @RequestBody @Valid AskBody body) {
        return bookings.ask(id, person, body.questionId());
    }

    @PostMapping("/jobs/{id}/questions/{question}/answer")
    View answer(@PathVariable UUID id, @PathVariable UUID question, @AuthenticationPrincipal UserPrincipal person,
                @RequestBody @Valid ReplyBody body) {
        return bookings.answer(id, person, question, body.answer());
    }
}
