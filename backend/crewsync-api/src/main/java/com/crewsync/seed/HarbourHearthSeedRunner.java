package com.crewsync.seed;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Runs the idempotent Harbour Hearth Bistro seed only when Spring profile 'demo' is active.
 */
@Component
@Profile("demo")
public class HarbourHearthSeedRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(HarbourHearthSeedRunner.class);

    private final HarbourHearthDemoSeeder seeder;
    private final String demoPassword;

    public HarbourHearthSeedRunner(
            HarbourHearthDemoSeeder seeder,
            @Value("${DEMO_SEED_PASSWORD:CrewSyncDemo!2026}") String demoPassword) {
        this.seeder = seeder;
        this.demoPassword = demoPassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        seeder.seed(demoPassword);
        log.info("Harbour Hearth Bistro demo seed check completed (idempotent).");
    }
}
