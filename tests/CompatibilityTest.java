package local.h6.tuner;

import java.util.HashMap;
import java.util.Map;
import static local.h6.tuner.MainActivity.*;

// Host-side test. No Activity instance, Android services or native libraries required.
public final class CompatibilityTest {
    static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }
    public static void main(String[] args) {
        check(!accessAllowed(false,false), "unverified defaults to read only");
        check(accessAllowed(false,true), "trial consent");
        check(accessAllowed(true,false), "verified needs no consent");
        String name = settingsName(false,"vendor/model:9/build","gameSession");
        check(!name.contains("/") && !name.equals("gameSession"), "separate valid preferences file");
        check(!name.equals(settingsName(false,"vendor/model:9/new","gameSession")), "firmware isolation");
        check(settingsName(true,FW,"gameSession").equals("gameSession"), "preserve H6 history");

        Map<String,String> sample = new HashMap<>();
        check(!nativeOn(sample) && !preferNative(sample), "missing picture API");
        sample.put("CurrentInputSource","0");
        sample.put("GameModeOption","1");
        sample.put("type","0");
        sample.put("state","1");
        check(preferNative(sample), "ordinary game mode can be requested");
        sample.put("currentTimingIdx","6");
        sample.put("currentHorizontalRes","3840");
        sample.put("currentVerticalRes","2160");
        sample.put("verticalFreq","60");
        sample.put("capabilityIdx","6");
        sample.put("DlpXPRMode","true");
        sample.put("HdSnapshot","1");
        check(!dlpSupported(sample) && !dlpEligible(sample,0x14010001L), "no DLP in trial");
        check(!canPreview(sample,"Output") && !canPreview(sample,"DlpXPRMode"), "no output trial");
        check(hdSnapshot(sample)==0, "no HD0 in trial");
        sample.put("Hardware","verified");
        check(dlpSupported(sample) && canPreview(sample,"Output") && hdSnapshot(sample)==1, "verified H6");
        System.out.println("Compatibility checks passed");
    }
}
