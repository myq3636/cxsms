package com.liugh.service.impl;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.baomidou.mybatisplus.mapper.EntityWrapper;
import com.baomidou.mybatisplus.service.impl.ServiceImpl;
import com.jcraft.jsch.ChannelSftp;
import com.liugh.base.BusinessException;
import com.liugh.entity.AdminInfo;
import com.liugh.entity.TemplateContent;
import com.liugh.entity.TemplateValueContent;
import com.liugh.mapper.TemplateMapper;
import com.liugh.service.ITemplateService;
import com.liugh.service.ITemplateValueService;
import com.liugh.service.util.ThirdPartyLoginHelper;
import com.liugh.util.QuotaManagerUtil;
import com.liugh.util.SFTPInfo;
import com.liugh.util.SFTPUtil;

import lombok.extern.slf4j.Slf4j;
@Service
@Slf4j
public class TemplateServiceImpl extends ServiceImpl<TemplateMapper, TemplateContent> implements ITemplateService {	

	@Value("${upload.routing.hosts}")
	private String uploadRoutingHosts;
	@Value("${upload.routing.ports}")
	private String uploadRoutingPorts;
	@Value("${upload.routing.passwords}")
	private String uploadRoutingPasswords;
	@Autowired
	public TemplateMapper templateMapper;
	@Value("${upload.sender.source.dir:/usr/local/king/sms/sender/upload}")
	private String uploadRoutingSourceDir;
	@Value("${reload.routing.hosts:172.24.52.245}")
	private String reloadRoutingHosts;
	@Value("${upload.template.dst.dir:/usr/local/a2p/conf/}")
	private String uploadRoutingDstDir;
	@Autowired
    ITemplateValueService templateVService;
	
	@Override
	public List<TemplateContent> findList(String contentkey) {
		List<TemplateContent> list = null;
		if(StringUtils.isNoneBlank(contentkey)) {
			list = templateMapper.selectList(new EntityWrapper<TemplateContent>().eq("contentkey", contentkey));			
		}else {
			list = templateMapper.selectList(new EntityWrapper<TemplateContent>());
		}
		return list;
	}

	@Override
	public boolean insertTemplate(AdminInfo admin, String contentKey, String content, String language) throws Exception {
		try {
			if(StringUtils.isBlank(contentKey) || "all".equalsIgnoreCase(contentKey)) {
				throw new BusinessException("contentKey不能为空");
			}
			contentKey = contentKey.trim();
			if(StringUtils.isBlank(content) ) {
				throw new BusinessException("content不能为空");
			}
			if(StringUtils.isBlank(language) ) {
				throw new BusinessException("language不能为空");
			}
			if("|".equalsIgnoreCase(content.substring(content.length()-1)) || content.contains("||")) {
				throw new BusinessException("content内容格式不对");
			}
			content = content.trim();
			if(content.contains(".") && !content.contains("\\.")) {
				content= content.split("\\.")[0]+"\\."+content.split("\\.")[1];
			}
			TemplateValueContent tvc = new TemplateValueContent();
			tvc.setContentkey(contentKey);
			tvc.setLanguage(language);
			if("english".equalsIgnoreCase(language)) {
				tvc.setContent(content);
			}else {
				tvc.setUnicodecontent(content);
			}
		    String time = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(System.currentTimeMillis(), "yyyy-MM-dd HH:mm:ss", "GMT+8");
			tvc.setCreatetime(time);
		    templateVService.insert(tvc);			
			List<TemplateContent> list = templateMapper.selectList(new EntityWrapper<TemplateContent>().eq("contentkey", contentKey).orderBy("id", false));
			if(list == null || list.isEmpty()) {
				TemplateContent template = new TemplateContent();							
				template.setContentkey(contentKey);
				template.setLanguage(language);
				if("english".equalsIgnoreCase(language)) {
					template.setContent(content);
				}else {
					template.setUnicodecontent(content);
				}
				templateMapper.insert(template);
			}else {
				for(TemplateContent tc: list) {
					if("english".equalsIgnoreCase(language)) {
						if(StringUtils.isNotBlank(tc.getContent())) {
							if(tc.getContent().contains("|"+content) || tc.getContent().contains(content+"|")) {
								return true;
							}
							tc.setContent(tc.getContent()+"|"+content);
						}else {
							tc.setContent(content);
						}
						
					}else {
						if(StringUtils.isNotBlank(tc.getUnicodecontent())) {
							if(tc.getUnicodecontent().contains("|"+content) || tc.getUnicodecontent().contains(content+"|")) {
								return true;
							}
							tc.setUnicodecontent(tc.getUnicodecontent()+"|"+content);
						}else {
							tc.setUnicodecontent(content);
						}
					}
					templateMapper.updateById(tc);
				}
			}								
			activeTemplate();
		} catch (Exception e) {
			log.error("insertTemplate to gateway server failed", e);
			return false;
		}
		
		return true;
	}
	
	@Override
	public boolean activeTemplate() throws Exception {
		try {
			Map<String, Object> map = new HashMap<String, Object>();
		    map.put("tcstatus", 1);
			templateMapper.deleteByMap(map);
			map.put("tcstatus", 2);
			templateMapper.deleteByMap(map);
			List<TemplateContent> list = templateMapper.selectList(new EntityWrapper<TemplateContent>().eq("tcstatus", 0).orderBy("id", false));		
			if(list == null || list.isEmpty()) {
				log.error("activeTemplate to gateway server failed");
				return false;
			}					
			refreshContentTemplateToFile();	
			//reload template
			String[] uploadDstHosts = reloadRoutingHosts.split(",");
			for(int i =0; i<uploadDstHosts.length; i++) {
				ThirdPartyLoginHelper.reloadCNTemplate(uploadDstHosts[i]);
			}
		} catch (Exception e) {
			log.error("activeTemplate to gateway server failed", e);
			return false;
		}
		
		return true;
	}
	
	private void refreshContentTemplateToFile() throws Exception{
		List<TemplateContent> list = templateMapper.selectList(new EntityWrapper<TemplateContent>().eq("tcstatus", 0));
		try {
			String fileName = "portalContentTemplate2.cfg";
			String src = uploadRoutingSourceDir+"/"+fileName;
			File wl = new File(src);
			List<String> numbers = new ArrayList();
			for(TemplateContent template: list){
				StringBuilder builder = new StringBuilder();
				builder.append("[").append(template.getContentkey())
				       .append("]");				
				numbers.add(builder.toString());
				if(StringUtils.isNotBlank(template.getContent())) {
					StringBuilder builder1 = new StringBuilder();
					builder1.append("English:"+template.getContent());
					numbers.add(builder1.toString());
				}
				if(StringUtils.isNotBlank(template.getUnicodecontent())) {
					StringBuilder builder1 = new StringBuilder();
					builder1.append("UNICODE:"+template.getUnicodecontent());
					numbers.add(builder1.toString());
				}
				
			}
			FileUtils.writeLines(wl, numbers);
			mergeFile();
		    String fileName1 = "portalContentTemplate.cfg";
		    String dst1 = uploadRoutingSourceDir+"/"+fileName1;
			uploadWhitelistFileToGatewayServer(dst1, fileName1);
			String currentTime = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(System.currentTimeMillis(), "yyyy-MM-dd_HH_mm_ss", "GMT+8");			
			String dst = uploadRoutingSourceDir+"/"+fileName1+"."+currentTime;
			File destFile = new File(dst);
			FileUtils.moveFile(new File(dst1), destFile);
		} catch (Exception e) {
			log.error("upload sender whitelist file to gateway server failed", e);
			throw e;
		}
	}
	
	public void mergeFile() throws Exception {
		String fileName = "portalContentTemplate1.cfg";
		String dst = uploadRoutingSourceDir+"/"+fileName;
		String fileTtContent = FileUtils.readFileToString(new File(dst), "UTF-8"); 
		
		String fileName1 = "portalContentTemplate2.cfg";
		String dst1 = uploadRoutingSourceDir+"/"+fileName1;
		String fileTtContent1 = FileUtils.readFileToString(new File(dst1), "UTF-8");
		
		fileTtContent1 = fileTtContent+"\n"+fileTtContent1;
		
		String fileName2 = "portalContentTemplate.cfg";
		String dst2 = uploadRoutingSourceDir+"/"+fileName2;
		FileUtils.writeStringToFile(new File(dst2), fileTtContent1, "UTF-8");
		
	}
	
	private void uploadWhitelistFileToGatewayServer(String src, String fileName)
			throws Exception {
		String dst = uploadRoutingDstDir+"/"+fileName;
		String[] uploadDstHosts = uploadRoutingHosts.split(",");
		String[] uploadDstPorts = uploadRoutingPorts.split(",");
		String[] uploadDstPwds = uploadRoutingPasswords.split(",");
		ChannelSftp sftp = null;
		try {
			SFTPInfo sftpInfo = new SFTPInfo(uploadDstHosts[0], "root", uploadDstPwds[0], 22, 60000, null, null);
	        sftp = SFTPUtil.connect(sftpInfo); 
	        SFTPUtil.upload(src, dst, sftp);
	        String host = null;
	        String port = null;
	        String pwd = null;
	        if (uploadDstHosts.length>1) {
				host = uploadDstHosts[1];
				if (uploadDstPorts.length>1) {
					port = uploadDstPorts[1];
				} else {
					port = uploadDstPorts[0];
				}
				if (uploadDstPwds.length>1) {
					pwd = uploadDstPwds[1];
				} else {
					pwd = uploadDstPwds[0];
				}
				SFTPInfo sftpInfo1 = new SFTPInfo(host, "root", pwd, 22, 60000, null, null);
		        sftp = SFTPUtil.connect(sftpInfo1); 
		        SFTPUtil.upload(src, dst, sftp);
			}
		
		} catch (Exception e) {
			throw e;
		}finally{
			sftp.disconnect();
		}				
	}
	
	
	

	@Override
	public boolean delTemplate(AdminInfo admin, String contentKey, String content, String language) throws Exception {
		try {
			if(StringUtils.isBlank(contentKey) ) {
				throw new BusinessException("contentKey不能为空");
			}
			contentKey = contentKey.trim();
			if(StringUtils.isBlank(content) ) {
				throw new BusinessException("content不能为空");
			}
			if(StringUtils.isBlank(language) ) {
				throw new BusinessException("language不能为空");
			}
			content = content.trim();
			if(content.contains(".") && !content.contains("\\.")) {
				content= content.split("\\.")[0]+"\\."+content.split("\\.")[1];
			}
			List<TemplateContent> list = templateMapper.selectList(new EntityWrapper<TemplateContent>().eq("contentkey", contentKey).orderBy("id", false));
			if(list == null || list.isEmpty()) {
				log.error("no contentkey for delete template "+contentKey);
				return false;
			}else {
				for(TemplateContent tc: list) {
					if("english".equalsIgnoreCase(language)) {
						if(StringUtils.isNotBlank(tc.getContent())) {
							String value = "";
							if(tc.getContent().contains("|"+content)) {
								value = tc.getContent().replace("|"+content, "");
							}else if(tc.getContent().contains(content+"|")) {
								value = tc.getContent().replace(content+"|", "");
							}else if(!tc.getContent().contains("|")&& tc.getContent().contains(content)) {
								value = tc.getContent().replace(content, "");
							}else {
								return false;
							}
							tc.setContent(value);
						}else {
							return false;
						}
						
					}else {
						if(StringUtils.isNotBlank(tc.getUnicodecontent())) {
							String value = "";
							if(tc.getUnicodecontent().contains("|"+content)) {
								value = tc.getUnicodecontent().replace("|"+content, "");
							}else if(tc.getUnicodecontent().contains(content+"|")) {
								value = tc.getUnicodecontent().replace(content+"|", "");
							}else if(!tc.getUnicodecontent().contains("|")&& tc.getUnicodecontent().contains(content)) {
								value = tc.getUnicodecontent().replace(content, "");
							}else {
								return false;
							}
							tc.setUnicodecontent(value);
						}else {
							return false;
						}
					}
					templateMapper.updateById(tc);
				}
			}								
			activeTemplate();
		} catch (Exception e) {
			log.error("insertTemplate to gateway server failed", e);
			return false;
		}
		
		return true;
	}
	
	@Override
	public boolean delTemplateByValue(AdminInfo admin, String contentKey, String content, String language) throws Exception {
		try {
			if(StringUtils.isBlank(contentKey) ) {
				throw new BusinessException("contentKey不能为空");
			}
			contentKey = contentKey.trim();
			if(StringUtils.isBlank(content) ) {
				throw new BusinessException("content不能为空");
			}
			if(StringUtils.isBlank(language) ) {
				throw new BusinessException("language不能为空");
			}
			List<TemplateContent> list = templateMapper.selectList(new EntityWrapper<TemplateContent>().eq("contentkey", contentKey).orderBy("id", false));
			if(list == null || list.isEmpty()) {
				log.error("no contentkey for delete template "+contentKey);
				return false;
			}else {
				for(TemplateContent tc: list) {
					if("english".equalsIgnoreCase(language)) {
						if(StringUtils.isNotBlank(tc.getContent())) {
							String value = "";
							if(tc.getContent().contains("|"+content)) {
								value = tc.getContent().replace("|"+content, "");
							}else if(tc.getContent().contains(content+"|")) {
								value = tc.getContent().replace(content+"|", "");
							}else if(!tc.getContent().contains("|")&& tc.getContent().contains(content)) {
								value = tc.getContent().replace(content, "");
							}else {
								return false;
							}
							tc.setContent(value);
						}else {
							return false;
						}
						
					}else {
						if(StringUtils.isNotBlank(tc.getUnicodecontent())) {
							String value = "";
							if(tc.getUnicodecontent().contains("|"+content)) {
								value = tc.getUnicodecontent().replace("|"+content, "");
							}else if(tc.getUnicodecontent().contains(content+"|")) {
								value = tc.getUnicodecontent().replace(content+"|", "");
							}else if(!tc.getUnicodecontent().contains("|")&& tc.getUnicodecontent().contains(content)) {
								value = tc.getUnicodecontent().replace(content, "");
							}else {
								return false;
							}
							tc.setUnicodecontent(value);
						}else {
							return false;
						}
					}
					templateMapper.updateById(tc);
				}
			}								
			activeTemplate();
		} catch (Exception e) {
			log.error("insertTemplate to gateway server failed", e);
			return false;
		}
		
		return true;
	}
	
	public static void main(String[] args) {
		String a = "abde.e||dt|ea\\.db";
		String b = "dtea\\.db";
		String value = a.replace("|"+b, "");
		//System.out.println(value);
		String content = "abd\\.te";//a.contains("||")
		if("|".equalsIgnoreCase(a.substring(a.length()-1))) {
			//content= content.split("\\.")[0]+"\\."+content.split("\\.")[1];
			System.out.println("匹配");
		}
		//System.out.println(content);
	}

}
