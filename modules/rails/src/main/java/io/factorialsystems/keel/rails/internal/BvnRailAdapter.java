package io.factorialsystems.keel.rails.internal;

import io.factorialsystems.keel.rails.BvnRail;
import io.factorialsystems.keel.rails.BvnVerification;
import org.springframework.stereotype.Component;

@Component
class BvnRailAdapter implements BvnRail {
  @Override
  public BvnVerification verify(String bvn) {
    throw new UnsupportedOperationException("BVN adapter - to be implemented (Phase 1)");
  }
}
