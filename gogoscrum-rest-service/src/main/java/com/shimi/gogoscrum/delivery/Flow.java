package com.shimi.gogoscrum.delivery;

import static com.shimi.gogoscrum.delivery.Delivery.*;

import com.shimi.gogoscrum.issue.model.*;
import org.springframework.stereotype.Service;

/**
 * 旧的通用工作项接口（/issues 的新建、修改、移列、指派、复制、删除）只保留读取。
 *
 * <p>V3 起需求走 RequirementApi，工作任务走 TaskApi，所有流转都有各自的校验、通知和记录，
 * 不允许绕过它们直接改字段。
 */
@Service
public class Flow {
  public final Delivery delivery;

  public Flow(Delivery d) {
    delivery = d;
  }

  public void validate(Issue old, Issue item, long p) {
    delivery.member(p);
    require(false, "请在「需求」或「任务」页面操作：新建、修改和状态流转都已迁移到新的接口");
  }

  public void rejectDelete(long p) {
    delivery.member(p);
    require(false, "工作任务请使用「取消任务」，需求请使用「关闭需求」，不再支持直接删除");
  }
}
