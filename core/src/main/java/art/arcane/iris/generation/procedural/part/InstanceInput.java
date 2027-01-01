package art.arcane.iris.generation.procedural.part;

import art.arcane.iris.pack.schema.annotation.FreeText;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.volmlib.util.documentation.Description;

@Description("One input of an embedded generator.")
public final class InstanceInput {
    @Required
    @FreeText
    @Description("Name declared by the linked procedural object.")
    private String name;

    @Required
    @Description("A number, range or reference to a parent param.")
    private ProceduralValue value = ProceduralValue.constant(1);

    public String name() { return name; }
    public ProceduralValue value() { return value; }
}
