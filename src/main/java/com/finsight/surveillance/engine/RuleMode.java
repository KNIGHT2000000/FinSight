package com.finsight.surveillance.engine;

/**
 * Lifecycle state of a surveillance rule specification.
 */
public enum RuleMode {
    /** Active production rule generating live compliance alerts. */
    CHAMPION,
    /** Candidate rule evaluated in shadow mode or deterministic replay without affecting live alerts. */
    CHALLENGER,
    /** Unverified draft (e.g. compiled from Typology Assistant output) awaiting QA testing. */
    DRAFT,
    /** Previously active rule superseded by a promoted challenger. */
    ARCHIVED
}
