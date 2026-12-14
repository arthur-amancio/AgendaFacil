package br.com.agendafacilpro.service;

import java.time.LocalDate;
import java.time.LocalTime;

import org.springframework.format.annotation.DateTimeFormat;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record ManualAppointmentRequest(
        @NotBlank(message = "Informe o nome do cliente.")
        @Size(max = 120, message = "Informe um nome menor.")
        String customerName,
        @NotBlank(message = "Informe o WhatsApp do cliente.")
        @Size(min = 10, max = 20, message = "O WhatsApp informado parece inválido.")
        @Pattern(regexp = "^[0-9()\\s+\\-.]{10,20}$", message = "O WhatsApp informado parece inválido.")
        String customerPhone,
        @NotNull(message = "Escolha um serviço.")
        Long serviceId,
        @NotNull(message = "Escolha um profissional.")
        Long professionalId,
        @NotNull(message = "Escolha a data.")
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
        LocalDate date,
        @NotNull(message = "Escolha o horário.")
        @DateTimeFormat(iso = DateTimeFormat.ISO.TIME)
        LocalTime time,
        @Size(max = 500, message = "A observação está muito longa.")
        String internalNote,
        Boolean forceBlockedCustomer
) {
    public ManualAppointmentRequest {
        // Browsers omit an unchecked checkbox. Treat omission as no override.
        forceBlockedCustomer = Boolean.TRUE.equals(forceBlockedCustomer);
    }
}
