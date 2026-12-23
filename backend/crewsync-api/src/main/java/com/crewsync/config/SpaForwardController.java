package com.crewsync.config;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Forwards non-API, non-static client-side SPA routes (React Router)
 * to index.html when frontend dist/ is packaged inside Spring Boot static resources.
 */
@Controller
public class SpaForwardController {

    @GetMapping({
            "/",
            "/login",
            "/schedule",
            "/absences",
            "/absences/{id}/recovery",
            "/team",
            "/settings",
            "/my-requests",
            "/my-schedule",
            "/my-availability"
    })
    public String forwardSpa() {
        return "forward:/index.html";
    }
}
