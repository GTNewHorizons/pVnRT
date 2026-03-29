package pvnrt.gas;

public class GasStats {

    public GasState state;
    /// The pressure in pascals
    public float pressure;
    /// The temperature in kelvin
    public float temperature;

    public GasStats() {
    }

    public GasStats(GasState state, float pressure, float temperature) {
        this.state = state;
        this.pressure = pressure;
        this.temperature = temperature;
    }
}
