package com.example.homework.notification.api;

import com.example.homework.notification.config.DispatchProperties.HistorySettings;
import com.example.homework.notification.domain.Dispatch;
import com.example.homework.notification.service.DispatchService;
import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping(value = DispatchController.PATH, produces = MediaType.APPLICATION_JSON_VALUE)
@OpenAPIDefinition(info = @Info(title = "Notification dispatch API", version = "v1"))
@ApiResponses(@ApiResponse(responseCode = "default",
        description = "Errors use RFC 9457 problem details",
        content = @io.swagger.v3.oas.annotations.media.Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE)))
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public class DispatchController {
    static final String PATH = "/api/v1/dispatches";
    private final DispatchService service;

    @Operation(summary = "Send a notification and record the attempt")
    @ResponseStatus(HttpStatus.CREATED)
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<DispatchResponse> create(@Valid @RequestBody CreateDispatchRequest request) {
        DispatchResponse response =
                DispatchResponse.from(service.send(request.channel(), request.recipient(), request.payload()));
        return ResponseEntity.created(URI.create(PATH + "/" + response.id())).body(response);
    }

    @Operation(summary = "List dispatches by descending ID; use the last ID as beforeId to continue.")
    @GetMapping
    public List<DispatchResponse> history(
            @Parameter(schema = @Schema(type = "integer", minimum = "1", maximum = "" + HistorySettings.MAX_LIMIT))
            @RequestParam(required = false) String limit,
            @Parameter(description = "Exclusive ID cursor; pass the last ID from the previous page.",
                    schema = @Schema(type = "integer", minimum = "1"))
            @RequestParam(required = false) @Positive Long beforeId) {
        List<Dispatch> dispatches = limit == null
                ? service.findRecentDispatches(beforeId)
                : service.findRecentDispatches(parseLimit(limit), beforeId);
        return dispatches.stream().map(DispatchResponse::from).toList();
    }

    private int parseLimit(String limit) {
        if (limit.matches("[0-9]{1,3}")) {
            int value = Integer.parseInt(limit);
            if (value >= 1 && value <= HistorySettings.MAX_LIMIT) {
                return value;
            }
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid limit");
    }

    @Operation(summary = "Read a recorded dispatch")
    @GetMapping("/{id}")
    public DispatchResponse find(@PathVariable @Positive long id) {
        return DispatchResponse.from(service.findDispatch(id));
    }
}
