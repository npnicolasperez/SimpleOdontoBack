package com.simpleodonto.profesional.dto;

import com.simpleodonto.profesional.domain.PlanContratado;
import com.simpleodonto.profesional.domain.PlanSolicitado;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

public record InvitarRequest(
        @NotBlank @Email String email,
        @NotBlank        String nombre,
        @NotBlank        String apellido,
                         PlanSolicitado plan,
                         PlanContratado planContratado // plan elegido en la landing (INICIAL | PROFESIONAL)
) {}
