package io.factorialsystems.keel.transaction.internal;

import io.factorialsystems.keel.transaction.TransactionService;
import io.factorialsystems.keel.transaction.command.Transfer;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
class TransactionServiceImpl implements TransactionService {

  private final TransferOrchestrator orchestrator;

  TransactionServiceImpl(TransferOrchestrator orchestrator) {
    this.orchestrator = orchestrator;
  }

  @Override
  public UUID transfer(Transfer command) {
    return orchestrator.transfer(command);
  }
}
