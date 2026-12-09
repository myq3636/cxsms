package com.liugh.service;


import java.util.List;

import com.liugh.entity.AdminInfo;
import com.liugh.entity.CMTemplateContent;
import com.liugh.entity.TemplateContent;
import com.baomidou.mybatisplus.service.IService;


public interface ICMTemplateService extends IService<CMTemplateContent> {

	public List<CMTemplateContent> findList(String name);
	public boolean insertTemplate(AdminInfo admin, String name, String facebookname, String language) throws Exception;
	public boolean updateTemplate(String name, String score) throws Exception;
	public boolean activeTemplate(int id, int failId) throws Exception;
	public boolean syncTemplate(AdminInfo admin) throws Exception;
}
