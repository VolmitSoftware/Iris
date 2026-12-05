package art.arcane.iris.command.specialhandlers;

import art.arcane.iris.pack.datapack.DatapackIngestService;
import art.arcane.iris.spi.IrisServices;

import java.util.Collection;

public final class InstalledDatapackHandler extends OpenSuggestionHandler {
    @Override
    protected Collection<String> suggestions() {
        return IrisServices.get(DatapackIngestService.class).installed().stream().map(entry -> entry.id).toList();
    }
}
