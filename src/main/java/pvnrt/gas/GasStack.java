package pvnrt.gas;

public class GasStack implements Cloneable {

    /// Type of gas
    public IGas gas;
    /// Amount of gas (in mols)
    public float amount;

    public GasStack(IGas gas, float amount) {
        this.gas = gas;
        this.amount = amount;
    }

    public boolean isEmpty() {
        return amount <= 0.00001;
    }

    @Override
    public GasStack clone() {
        try {
            return (GasStack) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new AssertionError();
        }
    }

    @Override
    public String toString() {
        return "GasStack{" + "gas=" + gas + ", amount=" + amount + '}';
    }
}
