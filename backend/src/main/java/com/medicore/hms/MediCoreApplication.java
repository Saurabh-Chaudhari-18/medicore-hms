package com.medicore.hms;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

import java.util.TimeZone;

@SpringBootApplication
@ConfigurationPropertiesScan
public class MediCoreApplication {

    public static void main(String[] args) {
        // Run in UTC whatever the computer's own setting. Windows reports India as "Asia/Calcutta",
        // a name PostgreSQL rejects. Dates shown to users are always converted to IST (see IndiaTime).
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        SpringApplication.run(MediCoreApplication.class, args);
    }
}
