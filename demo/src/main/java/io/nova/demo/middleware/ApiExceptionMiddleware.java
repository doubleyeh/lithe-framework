package io.nova.demo.middleware;

import io.nova.demo.common.ApiResponse;
import io.nova.demo.common.BusinessException;
import io.nova.demo.common.ErrorCode;
import io.nova.demo.support.CurrentUser;
import io.nova.demo.service.AuditService;
import io.nova.web.Middleware;
import io.nova.web.Next;
import io.nova.web.RequestContext;
import io.nova.web.ResponseContext;

/** 最外层中间件：统一异常映射 + 清理登录上下文。 */
public final class ApiExceptionMiddleware implements Middleware {

  private final AuditService audit;

  public ApiExceptionMiddleware(AuditService audit) {
    this.audit = audit;
  }

  @Override
  public void apply(RequestContext request, ResponseContext response, Next next) throws Exception {
    try {
      next.run();
    } catch (io.nova.validation.ValidationException ex) {
      respond(response, ErrorCode.PARAM_INVALID, ex.getMessage());
    } catch (BusinessException ex) {
      respond(response, ex.errorCode(), ex.getMessage());
    } catch (Exception ex) {
      respond(response, ErrorCode.SYSTEM_ERROR, ErrorCode.SYSTEM_ERROR.message());
    } finally {
      CurrentUser.clear();
    }
  }

  private void respond(ResponseContext response, ErrorCode code, String message) {
    if (response.isCommitted()) {
      return;
    }
    int status = switch (code) {
      case UNAUTHORIZED -> 401;
      case FORBIDDEN -> 403;
      case IP_RATE_LIMITED -> 429;
      default -> 200;
    };
    response.json(status, ApiResponse.fail(code, message));
  }
}
