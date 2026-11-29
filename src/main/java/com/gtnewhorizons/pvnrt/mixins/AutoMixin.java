package com.gtnewhorizons.pvnrt.mixins;

/// Generates an entry in [AutoMixins] for this mixin. The phase is inferred from the mixin's package: mixins in
/// `com.gtnewhorizons.pvnrt.mixins.early` are early, and mixins in `com.gtnewhorizons.pvnrt.mixins.late` are late.
public @interface AutoMixin {

    /// Defaults to the class name if not set
    String name() default "";

    String description();

    MixinSide side() default MixinSide.BOTH;

    /// The required mods for this mixin to be applied. Early mixins can only target mods with a coremod, and the
    /// coremod must be specified in [Mod].
    Mod[] requiredMods() default {};

    /// The mods that block this mixin from being applied. Early mixins can only target mods with a coremod, and the
    /// coremod must be specified in [Mod].
    Mod[] excludedMods() default {};

}
