package com.quizapp.backend.controller;

import com.quizapp.backend.dtos.product.TypedQuestion;
import com.quizapp.backend.exception.ConflictException;
import com.quizapp.backend.payloads.ApiResponse;
import com.quizapp.backend.payloads.ResponseDto;
import com.quizapp.backend.security.RateLimits;
import com.quizapp.backend.service.LiveSessions;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Locale;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/live")
@RequiredArgsConstructor
public class LiveController {
    private final LiveSessions live;
    private final RateLimits limits;

    @GetMapping("/sessions")
    public ResponseDto<?> list(Authentication host, @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.success(live.list(id(host), page, size));
    }

    @PostMapping("/sessions")
    public ResponseEntity<ResponseDto<LiveSessions.Snapshot>> create(Authentication host, @Valid @RequestBody LiveSessions.Create input) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(live.create(id(host), input)));
    }

    @GetMapping("/join/{pin}")
    public ResponseEntity<ResponseDto<LiveSessions.Preview>> preview(@PathVariable @Pattern(regexp = "[0-9]{6,8}") String pin) {
        return snapshot(live.preview(pin));
    }

    @PostMapping("/join/{pin}")
    public ResponseEntity<ResponseDto<LiveSessions.Joined>> join(Authentication actor,
            @PathVariable @Pattern(regexp = "[0-9]{6,8}") String pin,
            @Valid @RequestBody LiveSessions.Join input, HttpServletRequest request) {
        limits.require(RateLimits.Policy.START, request.getRemoteAddr());
        UUID student = actor != null && actor.getAuthorities().stream().anyMatch(role -> role.getAuthority().equals("ROLE_STUDENT"))
                ? id(actor) : null;
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(live.join(pin, input, student)));
    }

    @GetMapping("/sessions/{id}/host")
    public ResponseEntity<ResponseDto<LiveSessions.Snapshot>> host(Authentication host, @PathVariable UUID id) {
        return snapshot(live.host(id(host), id));
    }

    @GetMapping("/sessions/{id}/results")
    public ResponseEntity<ResponseDto<LiveSessions.Snapshot>> results(Authentication host, @PathVariable UUID id) {
        var result = live.host(id(host), id);
        if (result.state() != LiveSessions.State.FINISHED) {
            throw new ConflictException("The live session has no official result");
        }
        return snapshot(result);
    }

    @GetMapping({"/sessions/{id}/participant", "/sessions/{id}/participant/result"})
    public ResponseEntity<ResponseDto<LiveSessions.Snapshot>> participant(@PathVariable UUID id,
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String header, HttpServletRequest request) {
        return snapshot(live.participant(id, bearer(header), request.getRequestURI().endsWith("/result")));
    }

    @PostMapping("/sessions/{id}/invitations")
    public ResponseDto<LiveSessions.Invited> invite(Authentication host, @PathVariable UUID id,
            @Valid @RequestBody LiveSessions.Invite input) {
        return ApiResponse.success(live.invite(id(host), id, input));
    }

    @GetMapping("/sessions/{id}/media/{assetId}")
    public ResponseEntity<byte[]> media(@PathVariable UUID id, @PathVariable UUID assetId,
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String header) {
        var media = live.media(id, bearer(header), assetId);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header("X-Content-Type-Options", "nosniff")
                .contentType(org.springframework.http.MediaType.parseMediaType(media.type())).body(media.bytes());
    }

    @PostMapping("/sessions/{id}/{action:start|next|finish|cancel}")
    public ResponseEntity<ResponseDto<LiveSessions.Snapshot>> command(Authentication host, @PathVariable UUID id,
            @PathVariable String action, @Valid @RequestBody LiveSessions.Command input) {
        return snapshot(live.command(id(host), id, action(action), null, input.sequence()));
    }

    @PostMapping("/sessions/{id}/rounds/{rid}/{action:close|reveal}")
    public ResponseEntity<ResponseDto<LiveSessions.Snapshot>> round(Authentication host, @PathVariable UUID id,
            @PathVariable UUID rid, @PathVariable String action, @Valid @RequestBody LiveSessions.Command input) {
        return snapshot(live.command(id(host), id, action(action), rid, input.sequence()));
    }

    @PostMapping("/sessions/{id}/rounds/{rid}/answer")
    public ResponseDto<Void> answer(@PathVariable UUID id, @PathVariable UUID rid,
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String header,
            @RequestBody TypedQuestion.Answer input, HttpServletRequest request) {
        limits.require(RateLimits.Policy.SAVE, request.getRemoteAddr());
        live.answer(id, rid, bearer(header), input);
        return ApiResponse.success(null);
    }

    @DeleteMapping("/sessions/{id}/participants/{pid}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(Authentication host, @PathVariable UUID id, @PathVariable UUID pid) {
        live.remove(id(host), id, pid);
    }

    private static <T> ResponseEntity<ResponseDto<T>> snapshot(T data) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(data));
    }

    private static String bearer(String header) {
        return header != null && header.regionMatches(true, 0, "Bearer ", 0, 7) ? header.substring(7) : null;
    }

    private static UUID id(Authentication actor) {
        return UUID.fromString(actor.getName());
    }

    private static LiveSessions.Action action(String value) {
        return LiveSessions.Action.valueOf(value.toUpperCase(Locale.ROOT));
    }
}
