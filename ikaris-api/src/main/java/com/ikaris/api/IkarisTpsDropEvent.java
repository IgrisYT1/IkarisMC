package com.ikaris.api;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.NotNull;

/**
 * Fired on the main thread when IkarisMC detects TPS &lt; 18.0 or MSPT &gt; 45.0 ms.
 */
public class IkarisTpsDropEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();

    private final double tps;
    private final double mspt;
    private final double peakMspt;
    private final String topHotspot;
    private final String cause;

    public IkarisTpsDropEvent(double tps, double mspt, double peakMspt, String topHotspot, String cause) {
        super(false);
        this.tps = tps;
        this.mspt = mspt;
        this.peakMspt = peakMspt;
        this.topHotspot = topHotspot;
        this.cause = cause;
    }

    public double getTps() { return tps; }
    public double getMspt() { return mspt; }
    public double getPeakMspt() { return peakMspt; }
    public String getTopHotspot() { return topHotspot; }
    public String getCause() { return cause; }

    @Override
    public @NotNull HandlerList getHandlers() {
        return HANDLERS;
    }

    public static @NotNull HandlerList getHandlerList() {
        return HANDLERS;
    }
}
