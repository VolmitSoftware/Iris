package art.arcane.iris.pack;

/** How a platform's command parser takes the pack of an /iris pack command: Bukkit wants it keyed, Brigadier positional. */
public enum PackCommandSyntax {
    KEYED,
    POSITIONAL;

    public String validate(String pack) {
        return command("validate", pack);
    }

    public String compat(String pack) {
        return command("compat", pack);
    }

    public String actions(String pack) {
        return validate(pack) + "  |  " + compat(pack);
    }

    private String command(String subcommand, String pack) {
        String argument = this == KEYED ? "pack=" + pack : pack;
        return "/iris pack " + subcommand + " " + argument;
    }
}
