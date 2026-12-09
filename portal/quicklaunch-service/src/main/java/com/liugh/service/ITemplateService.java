package com.liugh.service;


import java.util.List;

import com.liugh.entity.AdminInfo;
import com.liugh.entity.TemplateContent;
import com.baomidou.mybatisplus.service.IService;


public interface ITemplateService extends IService<TemplateContent> {

	public List<TemplateContent> findList(String contentkey);
	public boolean insertTemplate(AdminInfo admin, String contentKey, String content, String language) throws Exception;
	public boolean delTemplate(AdminInfo admin, String contentKey, String content, String language) throws Exception;
	public boolean delTemplateByValue(AdminInfo admin, String contentKey, String content, String language) throws Exception;
	public boolean activeTemplate() throws Exception;
}
