package community.common;

public class ApiException extends RuntimeException {
    private final int status;
    private final String code;

    public ApiException(int status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public int status() { return status; }
    public String code() { return code; }

    public static ApiException invalid() {
        return new ApiException(400, "INVALID_INPUT", "请求参数不合法");
    }

    public static ApiException postUnavailable() {
        return new ApiException(404, "POST_UNAVAILABLE", "帖子不存在或不可访问");
    }

    public static ApiException commentUnavailable() {
        return new ApiException(404, "COMMENT_UNAVAILABLE", "评论不存在或不可访问");
    }

    public static ApiException boardUnavailable(int status) {
        return new ApiException(status, "BOARD_UNAVAILABLE", "所选板块不可用");
    }

    public static ApiException postNotEditable() {
        return new ApiException(409, "POST_NOT_EDITABLE", "当前帖子状态不允许修改");
    }
}
