package io.factorialsystems.keel.customer;

import io.factorialsystems.keel.customer.command.RegisterCustomer;
import java.util.UUID;

public interface CustomerService {
  UUID register(RegisterCustomer command);
}
