package com.easyquery.web.controller;

import com.easyquery.web.auth.LoginUser;
import com.easyquery.web.auth.UserContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class BaseController {

    protected final Logger logger = LoggerFactory.getLogger(this.getClass());

    /**
     * 获取当前登录用户 ID
     * @return 用户 ID
     */
    protected Long currentUserId() {
        LoginUser loginUser = UserContext.get();
        return loginUser == null ? null : loginUser.userId();
    }
}
