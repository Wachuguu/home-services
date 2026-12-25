package com.tasker.demo;

import com.tasker.account.AuthController;
import com.tasker.repository.UserRepository;
import com.tasker.security.UserPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** "Try as a client" and "Try as a worker", and the pretend SMS on the screen. */
@RestController
@Profile("demo")
@RequestMapping("/api/v1/demo")
public class DemoController {

    enum As { CLIENT, WORKER }
    record Start(@NotNull(message = "Choose client or worker.") As as) {}

    private final DemoVisitors visitors;
    private final DemoLimits limits;
    private final DemoSms sms;
    private final UserRepository users;

    DemoController(DemoVisitors visitors, DemoLimits limits, DemoSms sms, UserRepository users) {
        this.visitors = visitors;
        this.limits = limits;
        this.sms = sms;
        this.users = users;
    }

    @PostMapping("/start")
    ResponseEntity<Object> start(@RequestBody @Valid Start body, HttpServletRequest request) {
        limits.newVisitor(request.getRemoteAddr());
        return AuthController.answer(HttpStatus.CREATED, visitors.start(body.as() == As.WORKER), request);
    }

    /** Only the visitor's own messages. */
    @GetMapping("/messages")
    List<DemoSms.Message> messages(@AuthenticationPrincipal UserPrincipal person) {
        return sms.to(users.findById(person.getId()).orElseThrow().getPhoneNumber());
    }
}
