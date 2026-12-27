package art.arcane.iris.command.specialhandlers;

import art.arcane.iris.generation.procedural.ProceduralObjectCatalog;
import art.arcane.iris.generation.procedural.ProceduralVariants;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ObjectResourceLoader;
import art.arcane.volmlib.util.director.exceptions.DirectorParsingException;
import org.junit.Test;

import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class ObjectHandlerTest {
    @Test
    public void acceptsAListedObjectAndOneVariantOfARecipe() throws Exception {
        ProceduralObjectCatalog recipes = mock(ProceduralObjectCatalog.class);
        when(recipes.variants(anyString())).thenReturn(Optional.empty());
        when(recipes.variants("procedural/trees/Redwood#2")).thenReturn(Optional.of(mock(ProceduralVariants.class)));
        ObjectResourceLoader objects = mock(ObjectResourceLoader.class);
        when(objects.procedural()).thenReturn(recipes);
        when(objects.getPossibleKeys()).thenReturn(new String[]{"trees/oak", "procedural/trees/Redwood"});
        IrisData pack = mock(IrisData.class);
        when(pack.getObjectLoader()).thenReturn(objects);
        ObjectHandler handler = new ObjectHandler() {
            @Override
            public IrisData data() {
                return pack;
            }
        };

        assertEquals("trees/oak", handler.parse("Trees/Oak", false));
        assertEquals("procedural/trees/Redwood", handler.parse("procedural/trees/redwood", false));
        assertEquals("procedural/trees/Redwood#2", handler.parse("procedural/trees/redwood#2", false));
        for (String unknown : new String[]{"procedural/trees/redwood#40", "procedural/trees/elm#2", "trees/oak#1", "trees", ""}) {
            assertThrows(unknown, DirectorParsingException.class, () -> handler.parse(unknown, false));
        }
    }
}
