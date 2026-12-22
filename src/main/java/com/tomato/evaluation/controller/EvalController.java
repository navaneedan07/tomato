package com.tomato.evaluation.controller;

import com.tomato.evaluation.dto.EvalActorsRequest;
import com.tomato.evaluation.dto.EvalActorsResponse;
import com.tomato.evaluation.service.EvalService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/eval")
@ConditionalOnProperty(name = "tomato.eval.enabled", havingValue = "true")
@Tag(name = "Evaluation Hooks", description = "Automated evaluation actor seeding (enabled via ENABLE_EVAL_ENDPOINTS=true)")
public class EvalController {

    private final EvalService evalService;

    public EvalController(EvalService evalService) {
        this.evalService = evalService;
    }

    @PostMapping("/actors")
    @Operation(summary = "Seed riders, restaurants, and customers with JWTs and Redis GEO locations")
    public ResponseEntity<EvalActorsResponse> createActors(@Valid @RequestBody EvalActorsRequest request) {
        return ResponseEntity.ok(evalService.createActors(request));
    }
}
