package com.liugh.service;


import java.util.List;

import com.liugh.entity.AdminInfo;
import com.liugh.entity.TemplateValueContent;
import com.baomidou.mybatisplus.service.IService;


public interface ITemplateValueService extends IService<TemplateValueContent> {

	public List<TemplateValueContent> findList(String contentkey, String value);
	public boolean insertTemplateValue(AdminInfo admin,TemplateValueContent tvc);
	public boolean insertTemplate(AdminInfo admin, String contentKey, String content, String language) throws Exception;
	public boolean delTemplate(AdminInfo admin, int id) throws Exception;
}
