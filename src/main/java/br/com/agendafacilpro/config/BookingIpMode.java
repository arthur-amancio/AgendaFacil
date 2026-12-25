package br.com.agendafacilpro.config;

import org.springframework.context.ApplicationContextException;

public enum BookingIpMode {
    LEGACY_REMOTE_ADDR, UNKNOWN;

    public static BookingIpMode parse(String value) {
        for (var mode : values()) {
            if (mode.name().equals(value)) return mode;
        }
        throw new ApplicationContextException("APP_BOOKING_IP_MODE deve ser LEGACY_REMOTE_ADDR ou UNKNOWN.");
    }
}
