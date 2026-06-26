package io.factorialsystems.keel.compliance.internal;

import io.factorialsystems.keel.compliance.SanctionsScreening;
import io.factorialsystems.keel.compliance.ScreeningResult;
import org.springframework.stereotype.Service;

@Service
class SanctionsScreeningImpl implements SanctionsScreening {
  @Override
  public ScreeningResult check(String partyName) {
    throw new UnsupportedOperationException("Sanctions screening - to be implemented (Phase 1)");
  }
}
