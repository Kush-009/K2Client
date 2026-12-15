package dev.k2.client;

/** Read-only view of vanilla's prediction/acknowledgement ledger. */
public interface BreakAcknowledgements {
    int k2$currentSequence();
    int k2$acknowledgedSequence();
}
