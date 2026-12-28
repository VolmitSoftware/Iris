package art.arcane.iris.pack.value;

import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisSlopeClip;
import art.arcane.iris.structure.object.IrisObjectLimit;

import art.arcane.volmlib.util.documentation.Description;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import org.junit.Test;

import java.lang.reflect.Field;

import static org.junit.Assert.assertEquals;

public class SchemaMetadataCorrectionsTest {
    @Test
    public void objectHeightLimitsAdmitTheirDefaults() throws Exception {
        Field minimum = IrisObjectLimit.class.getDeclaredField("minimumHeight");
        Field maximum = IrisObjectLimit.class.getDeclaredField("maximumHeight");

        assertEquals(-2048D, minimum.getAnnotation(MinNumber.class).value(), 0D);
        assertEquals(2048D, minimum.getAnnotation(MaxNumber.class).value(), 0D);
        assertEquals(-2048D, maximum.getAnnotation(MinNumber.class).value(), 0D);
        assertEquals(2048D, maximum.getAnnotation(MaxNumber.class).value(), 0D);
    }

    @Test
    public void theSeaCanLieOnTheFloorOfTheDeepestWorld() throws Exception {
        Field sea = IrisDimension.class.getDeclaredField("fluidHeight");

        assertEquals(-2032D, sea.getAnnotation(MinNumber.class).value(), 0D);
        assertEquals(1024D, sea.getAnnotation(MaxNumber.class).value(), 0D);
    }

    @Test
    public void correctedTypesDescribeTheSchemaTheyExpose() {
        assertEquals("Limits object placement by minimum and maximum world height",
                IrisObjectLimit.class.getAnnotation(Description.class).value());
        assertEquals("Limits placement to a minimum and maximum terrain slope",
                IrisSlopeClip.class.getAnnotation(Description.class).value());
    }
}
