package com.kanban.api;

import com.kanban.security.AuthService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final AuthService auth;
    private final ApiMapper mapper;

    public AuthController(AuthService auth, ApiMapper mapper) {
        this.auth = auth;
        this.mapper = mapper;
    }

    @PostMapping(value = "/setup", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ApiDtos.Owner> setup(@Valid @RequestBody ApiDtos.CredentialsRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(mapper.toOwner(auth.initializeOwner(request.username(), request.password())));
    }

    @PostMapping(value = "/login", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiDtos.TokenResponse login(@Valid @RequestBody ApiDtos.CredentialsRequest request) {
        var issued = auth.login(request.username(), request.password());
        return new ApiDtos.TokenResponse(issued.token(), "Bearer", issued.expiresAt());
    }
}
