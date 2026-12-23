package com.crewsync.engine.fairness;

import com.crewsync.engine.model.EmployeeState;
import com.crewsync.engine.model.PolicyConfig;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class FairnessCalculator {

    private final FairnessConfig config;

    public FairnessCalculator(FairnessConfig config) {
        this.config = config;
    }

    public FairnessCalculator() {
        this(FairnessConfig.defaults());
    }

    public FairnessConfig config() {
        return config;
    }

    public double burdenIndex(EmployeeState employee, int scheduledWeekMinutes, int lookbackDays) {
        double target = employee.targetWeeklyMinutes();
        double weekRatio = clamp(scheduledWeekMinutes / target, 0.0, config.maxRatioClamp());

        double lookbackScale = 0.25 * target * (lookbackDays / 7.0);
        double extraRatio = (lookbackScale <= 0.0 || employee.extraMinutesLookback() <= 0)
                ? 0.0
                : clamp(employee.extraMinutesLookback() / lookbackScale, 0.0, config.maxRatioClamp());

        double combined = config.weekLoadWeight() * weekRatio + config.lookbackExtraWeight() * extraRatio;
        return clamp(combined, 0.0, config.maxRatioClamp());
    }

    /**
     * Computes fairness penalty = spread (stddev(B') * spreadScale) + convex overload tax
     * on employees gaining minutes above overloadThreshold.
     */
    public double calculatePenalty(List<EmployeeState> employees,
                                   Map<UUID, Integer> postPlanWeekMinutes,
                                   Map<UUID, Integer> addedMinutesByEmployee,
                                   PolicyConfig policy) {
        List<EmployeeState> active = employees.stream().filter(EmployeeState::active).toList();
        if (active.isEmpty()) {
            return 0.0;
        }

        double[] burdens = new double[active.size()];
        double sum = 0.0;
        double overloadTax = 0.0;

        for (int i = 0; i < active.size(); i++) {
            EmployeeState emp = active.get(i);
            int weekMin = postPlanWeekMinutes.getOrDefault(emp.id(), 0);
            int added = addedMinutesByEmployee.getOrDefault(emp.id(), 0);
            double b = burdenIndex(emp, weekMin, policy.fairnessLookbackDays());
            burdens[i] = b;
            sum += b;

            if (added > 0 && b > config.overloadThreshold()) {
                double excess = b - config.overloadThreshold();
                overloadTax += excess * excess * config.overloadTaxScale();
            }
        }

        double mean = sum / burdens.length;
        double variance = 0.0;
        for (double b : burdens) {
            double diff = b - mean;
            variance += diff * diff;
        }
        double stddev = Math.sqrt(variance / burdens.length);
        return stddev * config.spreadScale() + overloadTax;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
