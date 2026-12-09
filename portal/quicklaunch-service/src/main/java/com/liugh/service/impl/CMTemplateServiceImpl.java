package com.liugh.service.impl;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.BufferedWriter;
import java.io.BufferedReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.mapper.EntityWrapper;
import com.baomidou.mybatisplus.service.impl.ServiceImpl;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.jcraft.jsch.ChannelSftp;
import com.liugh.base.BusinessException;
import com.liugh.entity.AdminInfo;
import com.liugh.entity.CMTemplateContent;
import com.liugh.entity.SenderWhitelist;
import com.liugh.entity.TemplateContent;
import com.liugh.mapper.CMTemplateMapper;
import com.liugh.mapper.TemplateMapper;
import com.liugh.service.ICMTemplateService;
import com.liugh.service.ITemplateService;
import com.liugh.service.util.CustomerSSIDDictCacheManager;
import com.liugh.service.util.ThirdPartyLoginHelper;
import com.liugh.util.ComUtil;
import com.liugh.util.HttpUtil;
import com.liugh.util.QuotaManagerUtil;
import com.liugh.util.SFTPInfo;
import com.liugh.util.SFTPUtil;

import lombok.extern.slf4j.Slf4j;
@Service
@Slf4j
public class CMTemplateServiceImpl extends ServiceImpl<CMTemplateMapper, CMTemplateContent> implements ICMTemplateService {	

	@Value("${upload.routing.hosts}")
	private String uploadRoutingHosts;
	@Value("${upload.routing.ports}")
	private String uploadRoutingPorts;
	@Value("${upload.routing.passwords}")
	private String uploadRoutingPasswords;
	@Autowired
	public CMTemplateMapper templateMapper;
	@Value("${upload.template.source.dir:/usr/local/king/sms/sender/upload}")
	private String uploadRoutingSourceDir;
	@Value("${reload.routing.hosts:172.24.52.245}")
	private String reloadRoutingHosts;
	@Value("${upload.template.dst.dir:/usr/local/a2p/conf/}")
	private String uploadRoutingDstDir;
	@Value("${simulator.dd.url:${cm.template.dd.url:}}")
    private String dingDURL;
	
	@Value("${cm.template.sync.url:https://api.cm.com/channels/v1/accounts/1c4069b1-9d70-49ce-acb1-ac60285c1f1b/whatsapp/9f6abe21-68cc-40f4-a137-a221d8fe4a4c/templates}")
	private String cmTemplateSyncURL;
	
	@Override
	public List<CMTemplateContent> findList(String name) {
		List<CMTemplateContent> list = null;
		if(StringUtils.isNoneBlank(name)) {
			list = templateMapper.selectList(new EntityWrapper<CMTemplateContent>().like("name", name));			
		}else {
			list = templateMapper.selectList(new EntityWrapper<CMTemplateContent>());
		}
		if(list!=null && !list.isEmpty()) {
			Collections.sort(list);
		}
		return list;
	}

	@Override
	public boolean insertTemplate(AdminInfo admin, String name, String facebookname, String language) throws Exception {
		try {
			if(StringUtils.isBlank(name) ) {
				throw new BusinessException("contentKey不能为空");
			}
			
			if(StringUtils.isBlank(facebookname) ) {
				throw new BusinessException("content不能为空");
			}
								
			
		} catch (Exception e) {
			log.error("insertTemplate to gateway server failed", e);
			return false;
		}
		
		return true;
	}
	
	@Override
	public boolean activeTemplate(int id, int failId) throws Exception {
		try {
			Map<String, Object> map = new HashMap<String, Object>();
		    map.put("tcstatus", 1);
			templateMapper.deleteByMap(map);
			map.put("tcstatus", 2);
			templateMapper.deleteByMap(map);
			List<CMTemplateContent> list = templateMapper.selectList(new EntityWrapper<CMTemplateContent>().eq("tcstatus", 0).orderBy("id", false));		
			if(list == null || list.isEmpty()) {
				log.error("activeTemplate to gateway server failed");
				return false;
			}else {
				
			}					
			refreshWhitelistToFile();	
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
	
	private void refreshWhitelistToFile() throws Exception{
		List<CMTemplateContent> list = templateMapper.selectList(new EntityWrapper<CMTemplateContent>().eq("tcstatus", 1));
		try {
			String fileName = "portalContentTemplate.cfg";
			String src = uploadRoutingSourceDir+"/"+fileName;
			File wl = new File(src);
			List<String> numbers = new ArrayList();
			for(CMTemplateContent template: list){
				StringBuilder builder = new StringBuilder();
				builder.append("[").append(template.getTmkey())
				       .append("]");				
				numbers.add(builder.toString());
				StringBuilder builder1 = new StringBuilder();
				builder1.append("UNICODE:"+template.getName());
				numbers.add(builder1.toString());
			}
			FileUtils.writeLines(wl, numbers);
			uploadWhitelistFileToGatewayServer(src, fileName);
			String currentTime = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(System.currentTimeMillis(), "yyyy-MM-dd_HH_mm_ss", "GMT+8");			
			String dst = uploadRoutingSourceDir+"/"+fileName+"."+currentTime;
			File destFile = new File(dst);
			FileUtils.moveFile(wl, destFile);
		} catch (Exception e) {
			log.error("upload sender whitelist file to gateway server failed", e);
			throw e;
		}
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
	public boolean updateTemplate(String name, String score) throws Exception {
		List<CMTemplateContent> cmtemplateList = templateMapper.selectList(new EntityWrapper<CMTemplateContent>().eq("name", name));
		String level="";
		switch (score) {
		case "RED":
			level="low";
			break;
		case "YELLOW":
			level="medium";
			break;
		case "GREEN":
			level="high";
			break;
		default:
			level="other";
			break;
		}
		if(!"low".equalsIgnoreCase(level)) {
			return true;
		}
		String updateTime = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(System.currentTimeMillis(), "yyyy-MM-dd HH:mm:ss", "GMT+8");
		String ddAlertContent = "CM notice 1:CM WA template '"+name+"' score is '"+score+":"+level+"' at "+updateTime+", please change the template";
				
		if(cmtemplateList == null || cmtemplateList.isEmpty()) {
			log.error("the template "+name+" is not exsited in db, please check it asap");
			if("RED".equalsIgnoreCase(score)) {
				doSendDingDing (ddAlertContent);
			}
			//doSendDingDing ("cm wa template replace failed");
			return false;
		}else {
			for(CMTemplateContent temp: cmtemplateList) {
				if(temp.getTcstatus()==2) {
					log.info("the template "+name+" is expired.");
					return true;
				}
			}
		}
		for(CMTemplateContent temp: cmtemplateList) {
			temp.setUpdatetime(updateTime);
			temp.setScore(level);
			temp.setTcstatus(2);
			templateMapper.updateById(temp);
		}
		if("RED".equalsIgnoreCase(score)) {
			doSendDingDing (ddAlertContent);
		}
		//update template
		//String 
		String fileName = "portalContentTemplate1.cfg";
		String dst = uploadRoutingSourceDir+"/"+fileName;
		String fileTtContent = FileUtils.readFileToString(new File(dst), "UTF-8");
		if(fileTtContent.contains(name)) {
			String names[] = name.split("_");
			String newNames = "";
			for(int i=0; i<names.length-1; i++) {
				newNames=newNames+names[i]+"_";
			}
			int index = Integer.parseInt(names[names.length-1]);
			String maxNames = newNames+(index+5);
			newNames=newNames+(index+1);						
			List<CMTemplateContent> cmList = templateMapper.selectList(new EntityWrapper<CMTemplateContent>().eq("name", newNames));
			if(cmList == null || cmList.isEmpty()) {
				doSendDingDing ("CM notice 3:Template replaced failed, no template to replace the '"+name+" at "+updateTime+", please check the template ASAP");
			}else {
				replace(name, newNames, dst);
				doSendDingDing ("CM notice 2:The template of '"+name+"' has been replaced by '"+newNames+" at "+updateTime+", please double confirm it on portal");
			    for(CMTemplateContent cm: cmList) {
			    	cm.setTcstatus(1);
			    	templateMapper.updateById(cm);
			    }
			    mergeFile();
			    String fileName1 = "portalContentTemplate.cfg";
			    String dst1 = uploadRoutingSourceDir+"/"+fileName1;
			    uploadWhitelistFileToGatewayServer(dst1, fileName1);
			    //reload template
				String[] uploadDstHosts = reloadRoutingHosts.split(",");
				for(int i =0; i<uploadDstHosts.length; i++) {
					ThirdPartyLoginHelper.reloadCNTemplate(uploadDstHosts[i]);
				}
				String currentTime = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(System.currentTimeMillis(), "yyyy-MM-dd_HH_mm_ss", "GMT+8");			
				String backup = uploadRoutingSourceDir+"/"+fileName1+"."+currentTime;
				File destFile = new File(backup);
				FileUtils.moveFile(new File(dst1), destFile);
			}			
			
			List<CMTemplateContent> maxList = templateMapper.selectList(new EntityWrapper<CMTemplateContent>().eq("name", maxNames));
			if(maxList == null || maxList.isEmpty()) {
				doSendDingDing ("CM notice 4:The max number of template '"+newNames+" is less then 5 at "+updateTime+", please contact tac to create backup template");
			}
		}else {
			log.error("the template "+name+" is not exsited in portalContentTemplate.cfg, please check it asap");
		}
		return true;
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
	
	
	public static void replace(String oldString,String newString,String path){
        try {
            File file = new File(path);
            BufferedReader br = new BufferedReader(new FileReader(file));
            ArrayList<String> strings = new ArrayList<String>();
            String s;//读取的每一行数据
            while ((s=br.readLine()) != null){
                if (s.contains(oldString)) {
                    s = s.replace(oldString, newString);
                }
                strings.add(s);//将数据存入集合
            }
            BufferedWriter bw = new BufferedWriter(new FileWriter(file));
            for (String string : strings) {
                bw.write(string);//一行一行写入数据
                bw.newLine();//换行
            }
            bw.close();
        }catch (Exception e){
 
        }
    }
	
	 private void doSendDingDing (String content) {
	    	List<String> mobileList = Lists.newArrayList();
	        //组装请求内容
	        String reqStr = buildReqStr(content, true, mobileList);
	        //推送消息（http请求）
	        String result = HttpUtil.postJson(dingDURL, reqStr);
	        log.info("send dingding message, the response is:{}", result);
	}
	 
	 private static String buildReqStr(String content, boolean isAtAll, List<String> mobileList) {
	        //消息内容
	        Map<String, String> contentMap = Maps.newHashMap();
	        contentMap.put("content", content);

	        //通知人
	        Map<String, Object> atMap = Maps.newHashMap();
	        //1.是否通知所有人
	        atMap.put("isAtAll", isAtAll);
	        //2.通知具体人的手机号码列表
	        atMap.put("atMobiles", mobileList);

	        Map<String, Object> reqMap = Maps.newHashMap();
	        reqMap.put("msgtype", "text");
	        reqMap.put("text", contentMap);
	        reqMap.put("at", atMap);

	        return JSON.toJSONString(reqMap);
	  }

	@Override
	public boolean syncTemplate(AdminInfo admin) throws Exception {
		// TODO Auto-generated method stub
		List<CMTemplateContent> list = ThirdPartyLoginHelper.queryCMTemplate(cmTemplateSyncURL);
		if(list == null) {
			log.info("sync cm wa template is null");
			return true;
		}
		String updateTime = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(System.currentTimeMillis(), "yyyy-MM-dd HH:mm:ss", "GMT+8");
		for(CMTemplateContent cm: list) {
			String name = cm.getName().trim();
			List<CMTemplateContent> cmtemplateList = templateMapper.selectList(new EntityWrapper<CMTemplateContent>().eq("name", name));
			if(cmtemplateList==null || cmtemplateList.isEmpty()) {
				cm.setComment("sync by cm wa template");
				cm.setCreatetime(updateTime);
				cm.setOwner(admin.getUsername());
				cm.setTcstatus(0);
				templateMapper.insert(cm);
			}
		}
		return true;
	}

}
