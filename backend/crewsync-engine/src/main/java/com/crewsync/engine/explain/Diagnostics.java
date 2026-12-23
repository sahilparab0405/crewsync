package com.crewsync.engine.explain;

import java.util.List;

public record Diagnostics(List<GapDiagnostics> gaps) {
    public Diagnostics {
        gaps = List.copyOf(gaps == null ? List.of() : gaps);
    }
}
