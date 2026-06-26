package io.factorialsystems.keel.customer.internal;

import io.factorialsystems.keel.compliance.SanctionsScreening;
import io.factorialsystems.keel.customer.CustomerService;
import io.factorialsystems.keel.customer.command.RegisterCustomer;
import io.factorialsystems.keel.rails.BvnRail;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
class CustomerServiceImpl implements CustomerService {

  private final BvnRail bvn;
  private final SanctionsScreening screening;

  CustomerServiceImpl(BvnRail bvn, SanctionsScreening screening) {
    this.bvn = bvn;
    this.screening = screening;
  }

  @Override
  public UUID register(RegisterCustomer command) {
    throw new UnsupportedOperationException("Customer registration - to be implemented");
  }
}
