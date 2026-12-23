package com.crewsync.recovery;

import com.crewsync.engine.constraint.HardConstraintChecker;
import com.crewsync.engine.explain.ExplanationBuilder;
import com.crewsync.engine.fairness.FairnessCalculator;
import com.crewsync.engine.fairness.FairnessConfig;
import com.crewsync.engine.planner.BoundedChainRepairPlanner;
import com.crewsync.engine.planner.RecoveryPlanner;
import com.crewsync.engine.scoring.SoftScorer;
import com.crewsync.engine.scoring.SoftWeights;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the pure-Java crewsync-engine components into Spring without adding
 * any framework annotations or dependencies to crewsync-engine itself.
 */
@Configuration
public class RecoveryEngineConfig {

    @Bean
    public HardConstraintChecker hardConstraintChecker() {
        return new HardConstraintChecker();
    }

    @Bean
    public FairnessConfig fairnessConfig() {
        return FairnessConfig.defaults();
    }

    @Bean
    public FairnessCalculator fairnessCalculator(FairnessConfig fairnessConfig) {
        return new FairnessCalculator(fairnessConfig);
    }

    @Bean
    public SoftWeights softWeights() {
        return SoftWeights.defaults();
    }

    @Bean
    public SoftScorer softScorer(SoftWeights softWeights, FairnessCalculator fairnessCalculator) {
        return new SoftScorer(softWeights, fairnessCalculator);
    }

    @Bean
    public ExplanationBuilder explanationBuilder() {
        return new ExplanationBuilder();
    }

    @Bean
    public RecoveryPlanner recoveryPlanner(HardConstraintChecker checker,
                                           SoftScorer scorer,
                                           ExplanationBuilder explainer) {
        return new BoundedChainRepairPlanner(checker, scorer, explainer);
    }
}
