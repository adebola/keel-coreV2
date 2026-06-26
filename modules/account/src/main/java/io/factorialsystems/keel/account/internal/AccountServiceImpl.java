package io.factorialsystems.keel.account.internal;

import io.factorialsystems.keel.account.AccountService;
import io.factorialsystems.keel.account.command.OpenAccount;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
class AccountServiceImpl implements AccountService {

  @Override
  public UUID openAccount(OpenAccount command) {
    throw new UnsupportedOperationException("Account opening - to be implemented");
  }

  @Override
  public void assertPostingAllowed(UUID accountId) {
    throw new UnsupportedOperationException("Account state guard - to be implemented");
  }
}
