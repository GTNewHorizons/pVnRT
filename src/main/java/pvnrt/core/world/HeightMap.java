package pvnrt.core.world;

public interface HeightMap {

    /// Gets the height (in blocks) for a given column. This is the Y level of the top-most block.
    int getHeight(int x, int z);

}
