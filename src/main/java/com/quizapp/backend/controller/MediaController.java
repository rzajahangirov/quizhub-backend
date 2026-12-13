package com.quizapp.backend.controller;

import com.quizapp.backend.payloads.ApiResponse;
import com.quizapp.backend.payloads.ResponseDto;
import com.quizapp.backend.service.MediaAssets;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.security.Principal;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/media")
@RequiredArgsConstructor
public class MediaController {
    private final MediaAssets media;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseDto<MediaAssets.Uploaded> upload(Principal teacher, @RequestParam MultipartFile file) {
        return ApiResponse.success(media.upload(UUID.fromString(teacher.getName()), file));
    }

    @GetMapping("/{id}")
    public ResponseEntity<byte[]> get(Principal user, @PathVariable UUID id,
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        String capability = authorization != null && authorization.regionMatches(true, 0, "Bearer ", 0, 7)
                ? authorization.substring(7) : null;
        var content = media.get(user == null ? null : UUID.fromString(user.getName()), capability, id);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(content.type()))
                .cacheControl(CacheControl.noStore()).body(content.bytes());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(Principal teacher, @PathVariable UUID id) {
        media.delete(UUID.fromString(teacher.getName()), id);
    }
}
