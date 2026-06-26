package io.factorialsystems.keel.rails;

/** NIBSS BVN validation adapter. */
public interface BvnRail {
  BvnVerification verify(String bvn);
}
