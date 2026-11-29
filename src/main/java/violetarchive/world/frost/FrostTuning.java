package violetarchive.world.frost;

import violetarchive.core.Settings;

/**
 * {@code world.frost} config: where the frozen underside appears and how much
 * grows there. Read once at enable; only chunks generated afterwards change.
 *
 * @param enabled       false turns the populator off (existing chunks keep what they have)
 * @param coverage      share of the outer End (by area) whose island undersides freeze
 * @param spikeLength   multiplier on ice spike lengths (hero spikes are 16-30 at 1.0)
 * @param spikeDensity  multiplier on how many spikes grow
 * @param fungi         false grows no hanging frost fungi (their thawed patches go too)
 * @param fungusDensity multiplier on how many fungi grow inside a colony
 */
public record FrostTuning(boolean enabled, double coverage, double spikeLength, double spikeDensity,
                          boolean fungi, double fungusDensity) {
    public static final FrostTuning DEFAULT = new FrostTuning(true, 0.22, 1.0, 1.0, true, 1.0);

    public static FrostTuning from(Settings s) {
        return new FrostTuning(
                s.flag("enabled", DEFAULT.enabled),
                s.num("coverage", DEFAULT.coverage, 0.0, 1.0),
                s.num("spike-length", DEFAULT.spikeLength, 0.4, 1.5),
                s.num("spike-density", DEFAULT.spikeDensity, 0.0, 3.0),
                s.flag("fungi", DEFAULT.fungi),
                s.num("fungus-density", DEFAULT.fungusDensity, 0.0, 2.0));
    }
}
