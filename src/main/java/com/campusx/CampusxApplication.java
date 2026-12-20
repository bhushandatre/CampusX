package com.campusx;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Entry point. @SpringBootApplication = @Configuration + @EnableAutoConfiguration + @ComponentScan.
 * Component scanning starts at this package (com.campusx), so every feature package below it is picked up.
 */
@SpringBootApplication
public class CampusxApplication {

    public static void main(String[] args) {
        SpringApplication.run(CampusxApplication.class, args);
    }
}
