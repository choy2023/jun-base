package dev.junhub.base.config;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Directory-style URLs for the static tools. Spring Boot serves static/index.html at "/" as a welcome
 * page, but it does NOT treat static/<tool>/index.html as the default for "/<tool>/" — that would 404.
 * One line per tool here keeps the URLs clean (/base/shift/, not /base/shift/index.html) so the
 * landing-page registry, the ADR links and the CV all use the same shape as jun-hub's /hub/tools/x/.
 */
@Controller
public class ToolPagesController {

    @GetMapping({"/shift", "/shift/"})
    public String shiftPlanner() {
        return "forward:/shift/index.html";
    }
}
