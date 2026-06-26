package io.factorialsystems.keel.account;

import io.factorialsystems.keel.account.command.OpenAccount;
import java.util.UUID;

/** Published API of the account module. */
public interface AccountService {

  UUID openAccount(OpenAccount command);

  /** Guard used by orchestrators before posting: throws if the account cannot be posted to. */
  void assertPostingAllowed(UUID accountId);
}
