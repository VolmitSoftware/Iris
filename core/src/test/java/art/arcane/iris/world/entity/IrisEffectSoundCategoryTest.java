package art.arcane.iris.world.entity;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class IrisEffectSoundCategoryTest {
    @Test
    public void soundCategoryIsStoredAsAPlainStringField() throws NoSuchFieldException {
        assertEquals(String.class, IrisEffect.class.getDeclaredField("soundCategory").getType());
    }

    @Test
    public void soundCategoryDefaultsToMaster() {
        assertEquals("master", new IrisEffect().getSoundCategoryKey());
        assertEquals("master", new IrisEffect().setSoundCategory(null).getSoundCategoryKey());
        assertEquals("master", new IrisEffect().setSoundCategory("  ").getSoundCategoryKey());
    }

    @Test
    public void soundCategoryKeyIgnoresCaseAndSurroundingSpace() {
        assertEquals("ambient", new IrisEffect().setSoundCategory(" Ambient ").getSoundCategoryKey());
        assertEquals("music", new IrisEffect().setSoundCategory("MUSIC").getSoundCategoryKey());
    }
}
