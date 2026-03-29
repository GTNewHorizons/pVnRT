package pvnrt.gradient;

import com.github.bsideup.jabel.Desugar;

@Desugar
public record GradientUpdate(int ebsX, int ebsY, int ebsZ, GradientBuffer buffer) {

}
