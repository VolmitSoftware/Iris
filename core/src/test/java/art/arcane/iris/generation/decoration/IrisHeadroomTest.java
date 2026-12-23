package art.arcane.iris.generation.decoration;

import com.google.gson.Gson;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class IrisHeadroomTest {
    @Test
    public void untouchedHeadroomTakesEveryCave() {
        IrisHeadroom headroom = new IrisHeadroom();
        assertTrue(headroom.isDefault());
        assertTrue(headroom.allows(1));
        assertTrue(headroom.allows(900));
    }

    @Test
    public void bothLimitsAreInclusive() {
        IrisHeadroom headroom = new IrisHeadroom().setMin(5).setMax(12);
        assertFalse(headroom.isDefault());
        assertFalse(headroom.allows(4));
        assertTrue(headroom.allows(5));
        assertTrue(headroom.allows(12));
        assertFalse(headroom.allows(13));
    }

    @Test
    public void theHighestMaximumHasNoUpperLimit() {
        IrisHeadroom headroom = new IrisHeadroom().setMin(20);
        assertFalse(headroom.isDefault());
        assertFalse(headroom.allows(19));
        assertTrue(headroom.allows(400));
    }

    @Test
    public void decoratorsReadTheRuleFromJson() {
        Gson gson = new Gson();
        assertTrue(gson.fromJson("{}", IrisDecorator.class).getHeadroom().isDefault());
        assertEquals(new IrisHeadroom(6, 256), gson.fromJson("{\"headroom\":{\"min\":6}}", IrisDecorator.class).getHeadroom());
    }
}
