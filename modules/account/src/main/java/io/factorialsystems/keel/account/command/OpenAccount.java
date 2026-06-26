package io.factorialsystems.keel.account.command;

import io.factorialsystems.keel.account.NormalSide;

/** Open an account fixed to one asset and one normal balance side. */
public record OpenAccount(
    String idempotencyKey, String assetCode, NormalSide normalSide, String classification) {}
