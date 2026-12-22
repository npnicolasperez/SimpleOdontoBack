package com.simpleodonto.plan.controller;

import com.simpleodonto.plan.dto.PrecioPlanDto;
import com.simpleodonto.plan.dto.PrecioPlanRequest;
import com.simpleodonto.plan.service.PrecioPlanService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** GET es público (lo usa la landing); PUT solo admins (SecurityConfig). */
@RestController
@RequestMapping("/api/planes/precios")
@RequiredArgsConstructor
public class PrecioPlanController {

    private final PrecioPlanService precioPlanService;

    @GetMapping
    public List<PrecioPlanDto> listar() {
        return precioPlanService.listar();
    }

    @PutMapping
    public List<PrecioPlanDto> actualizar(@RequestBody List<PrecioPlanRequest> cambios) {
        return precioPlanService.actualizar(cambios);
    }
}
