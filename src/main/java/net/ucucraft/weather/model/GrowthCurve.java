package net.ucucraft.weather.model;

/**
 * Growth share by temperature: 0 below min and above max, 1 between the optimum bounds,
 * linear between.
 */
public record GrowthCurve(double min, double optimumLow, double optimumHigh, double max) {
    public double factor(double celsius) {
        if (celsius <= min || celsius >= max) return 0;
        if (celsius < optimumLow) return (celsius - min) / (optimumLow - min);
        if (celsius > optimumHigh) return (max - celsius) / (max - optimumHigh);
        return 1;
    }
}
