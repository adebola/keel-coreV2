package io.factorialsystems.keel.transaction;

import io.factorialsystems.keel.transaction.command.Transfer;
import java.util.UUID;

/** Published API of the transaction module. */
public interface TransactionService {
  UUID transfer(Transfer command);
}
