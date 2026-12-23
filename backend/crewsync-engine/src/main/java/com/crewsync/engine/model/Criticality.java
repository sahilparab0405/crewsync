package com.crewsync.engine.model;

public enum Criticality {
    LOW(1),
    STANDARD(2),
    HIGH(3),
    CRITICAL(4);

    private final int rank;

    Criticality(int rank) {
        this.rank = rank;
    }

    public int rank() {
        return rank;
    }

    public boolean isHigherThan(Criticality other) {
        return this.rank > other.rank;
    }
}
