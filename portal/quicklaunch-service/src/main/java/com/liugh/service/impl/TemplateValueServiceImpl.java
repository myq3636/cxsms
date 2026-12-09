package com.liugh.service.impl;



import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.baomidou.mybatisplus.mapper.EntityWrapper;
import com.baomidou.mybatisplus.service.impl.ServiceImpl;
import com.liugh.entity.AdminInfo;
import com.liugh.entity.TemplateValueContent;
import com.liugh.mapper.TemplateMapper;
import com.liugh.mapper.TemplateValueMapper;
import com.liugh.service.ITemplateService;
import com.liugh.service.ITemplateValueService;

import lombok.extern.slf4j.Slf4j;
@Service
@Slf4j
public class TemplateValueServiceImpl extends ServiceImpl<TemplateValueMapper, TemplateValueContent> implements ITemplateValueService {
	@Autowired
	public TemplateMapper templateMapper;
	
	@Autowired
	public TemplateValueMapper templateValueMapper;
	
	@Autowired
	public ITemplateService templateService;
	
	@Override
	public List<TemplateValueContent> findList(String contentkey, String value) {
		if(StringUtils.isNoneBlank(value)) {
			value = value.trim();
			if(value.contains(".") && !value.contains("\\.")) {
				value= value.split("\\.")[0]+"\\."+value.split("\\.")[1];
			}
		}		
		List<TemplateValueContent> list = new ArrayList<>();
		if(StringUtils.isNoneBlank(contentkey) && StringUtils.isNoneBlank(value)) {
			List<TemplateValueContent> temp = templateValueMapper.selectList(new EntityWrapper<TemplateValueContent>().eq("contentkey", contentkey).eq("content", value));	
			if(temp!=null && !temp.isEmpty()) {
				list.addAll(temp);
			}
			List<TemplateValueContent> temp1 = templateValueMapper.selectList(new EntityWrapper<TemplateValueContent>().eq("contentkey", contentkey).eq("unicodecontent", value));	
			if(temp1!=null && !temp1.isEmpty()) {
				list.addAll(temp1);
			}
		}else if(StringUtils.isNoneBlank(contentkey)){
			List<TemplateValueContent> temp = templateValueMapper.selectList(new EntityWrapper<TemplateValueContent>().eq("contentkey", contentkey));	
			if(temp!=null && !temp.isEmpty()) {
				list.addAll(temp);
			}
		}else if(StringUtils.isNoneBlank(value)){
			List<TemplateValueContent> temp = templateValueMapper.selectList(new EntityWrapper<TemplateValueContent>().eq("content", value));	
			if(temp!=null && !temp.isEmpty()) {
				list.addAll(temp);
			}
			List<TemplateValueContent> temp1 = templateValueMapper.selectList(new EntityWrapper<TemplateValueContent>().eq("unicodecontent", value));	
			if(temp1!=null && !temp1.isEmpty()) {
				list.addAll(temp1);
			}
		}else {
			List<TemplateValueContent> temp = templateValueMapper.selectList(new EntityWrapper<TemplateValueContent>());	
			if(temp!=null && !temp.isEmpty()) {
				list.addAll(temp);
			}
		}
		if(!list.isEmpty()) {
			Collections.sort(list);
		}
		return list;		
	}

	@Override
	public boolean insertTemplateValue(AdminInfo admin, TemplateValueContent tvc) {
		templateValueMapper.insert(tvc);
		return false;
	}

	@Override
	public boolean insertTemplate(AdminInfo admin, String contentKey, String content, String language)
			throws Exception {
		
		return false;
	}

	@Override
	public boolean delTemplate(AdminInfo admin, int id) throws Exception {
		TemplateValueContent tvc = templateValueMapper.selectById(id);
		String contentKey = tvc.getContentkey();
		String language = tvc.getLanguage();
		String content = tvc.getContent();
		if(!"english".equalsIgnoreCase(language)) {
			content = tvc.getUnicodecontent();
		}		
		templateService.delTemplateByValue(admin, contentKey, content, language);
		templateValueMapper.deleteById(id);
		return true;
	}

	
}
