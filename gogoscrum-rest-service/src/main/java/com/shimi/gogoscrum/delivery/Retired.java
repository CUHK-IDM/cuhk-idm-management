package com.shimi.gogoscrum.delivery;

import com.shimi.gsf.core.exception.BaseServiceException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/** V2 的旧接口：V3 起返回 410，提示改用新的需求与任务接口。 */
@RestController
public class Retired {
  @RequestMapping({
    "/issues/{id}/plan",
    "/issues/{id}/requirement-acceptance",
    "/issues/{id}/children",
    "/issues/{id}/actions",
    "/issues/{id}/delivery",
    "/issues/{id}/test-options",
    "/issues/{id}/reviews",
    "/issues/{id}/acceptances",
    "/issues/{id}/return",
    "/issues/{id}/blockers",
    "/issues/{id}/collaborators",
    "/issues/{id}/collaborators/{u}",
    "/issues/{id}/milestones",
    "/issues/{id}/milestones/{mid}",
    "/issues/{id}/milestones/{mid}/done",
    "/issues/{id}/test-cases",
    "/issues/{id}/test-cases/{caseId}",
    "/issues/{id}/delay-requests",
    "/issues/{id}/delay-requests/{rid}/{decision}",
    "/projects/{p}/delay-requests",
    "/projects/{p}/suggestions",
    "/projects/{p}/suggestions/{id}/{decision}",
    "/projects/{p}/milestone-templates",
    "/projects/{p}/milestone-templates/{mid}",
    "/projects/{p}/work-queue"
  })
  public void gone() {
    throw new BaseServiceException("deliveryRetired", "该功能已在 V3 中调整，请刷新页面后使用新的需求与任务页面", HttpStatus.GONE);
  }
}
