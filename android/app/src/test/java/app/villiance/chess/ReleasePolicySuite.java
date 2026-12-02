package app.villiance.chess;

import org.junit.Test;

/** Gradle runs this. The same checks also run from {@link ReleasePolicyTest#main}. */
public class ReleasePolicySuite {
    @Test
    public void updatePolicy() {
        ReleasePolicyTest.runAll();
    }
}
