package com.airconcepts.dashboard.workitems.operations;

import com.airconcepts.dashboard.security.CurrentUser;
import com.airconcepts.dashboard.vwork.VworkClient;
import com.airconcepts.dashboard.vwork.VworkConnectionService;
import com.airconcepts.dashboard.vwork.VworkFailure;
import com.airconcepts.dashboard.web.ApiFailure;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class VworkJobTemplatesService {
  @io.swagger.v3.oas.annotations.media.Schema(name = "VworkJobTemplates", requiredProperties = {"templates"})
  public record Result(List<VworkClient.Template> templates, String preferredTemplate) {
    public Result { templates = List.copyOf(templates); }
    public Result(List<VworkClient.Template> templates) { this(templates, null); }
  }
  private final VworkJobDraftContext contexts;
  private final VworkConnectionService connections;
  /** DEF-097: the template already chosen for this quote, offered first. */
  @org.springframework.beans.factory.annotation.Autowired(required = false)
  private QuoteTemplateChoice choice;
  public VworkJobTemplatesService(VworkJobDraftContext contexts, VworkConnectionService connections) {
    this.contexts = contexts; this.connections = connections;
  }
  public Result list(CurrentUser user, UUID entity, UUID item) {
    var before = contexts.load(user, entity, item);
    var access = connections.syncAccess();
    List<VworkClient.Template> templates;
    try { templates = access.provider().templates(access.credential()); }
    catch (VworkFailure failure) {
      connections.recordRateLimit(access, failure);
      throw new ApiFailure(HttpStatus.BAD_GATEWAY, "VWORK_TEMPLATES_UNAVAILABLE", "vWork templates could not be read. Try again later.");
    }
    var after = connections.syncAccess();
    if (!before.equals(contexts.load(user, entity, item)) || !access.revision().equals(after.revision())
        || access.provider() != after.provider())
      throw new ApiFailure(HttpStatus.CONFLICT, "WORK_ITEM_CHANGED", "The job or connection changed. Refresh and try again.");
    // Only offered when it is still one of vWork's templates; otherwise the person picks again.
    String preferred = choice == null ? null : choice.chosen(entity, item)
        .filter(ref -> templates.stream().anyMatch(t -> ref.equals(t.id()))).orElse(null);
    return new Result(templates, preferred);
  }
}
