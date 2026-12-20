package art.arcane.iris.command.specialhandlers;

import art.arcane.iris.pack.datapack.DatapackIngestService;
import art.arcane.volmlib.util.director.exceptions.DirectorParsingException;

import java.util.Collection;

public final class InstalledDatapackHandler extends OpenSuggestionHandler {
    @Override
    public String parse(String input, boolean force) throws DirectorParsingException {
        String id = super.parse(input, force);
        if (id.isEmpty() || !suggestions().contains(id)) {
            throw new DirectorParsingException("Unknown installed datapack " + id);
        }
        return id;
    }

    @Override
    protected Collection<String> suggestions() {
        return DatapackIngestService.installed().stream().map(entry -> entry.id).toList();
    }
}
