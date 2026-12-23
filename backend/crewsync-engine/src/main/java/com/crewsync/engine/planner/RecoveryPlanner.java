package com.crewsync.engine.planner;

import com.crewsync.engine.api.RecoveryResult;
import com.crewsync.engine.model.PlanningSnapshot;

public interface RecoveryPlanner {
    RecoveryResult plan(PlanningSnapshot snapshot);
}
