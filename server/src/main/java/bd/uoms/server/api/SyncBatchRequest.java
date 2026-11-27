package bd.uoms.server.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;

public record SyncBatchRequest(@NotEmpty @Size(max = 100) List<@Valid SyncEventRequest> events) {}
