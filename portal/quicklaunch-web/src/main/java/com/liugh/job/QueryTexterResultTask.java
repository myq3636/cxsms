package com.liugh.job;

import java.sql.Date;
import java.text.SimpleDateFormat;
import java.util.List;

import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.baomidou.mybatisplus.mapper.EntityWrapper;
import com.liugh.base.TexterJsonResult;
import com.liugh.entity.TexterMsgInfo;
import com.liugh.mapper.OperatorInfoMapper;
import com.liugh.mapper.TexterMsgInfoMapper;
import com.liugh.service.util.ThirdPartyLoginHelper;

import lombok.extern.slf4j.Slf4j;

@Component
@Slf4j
public class QueryTexterResultTask {
	
	@Value("${cm.texter.url}")
	private String texterURL;
	
	@Value("${cm.texter.token}")
	private String texterToken;
	
	@Value("${cm.texter.account}")
	private String texterAccount;
	
	@Value("${cm.texter.msg.expire.inmin:60}")
	private String texterMsgExpireInMin;
	
	@Value("${cm.texter.msg.delete.inday:30}")
	private String texterMsgDeleteInDay;

    @Autowired
    private OperatorInfoMapper operatorInfoMapper;
    
    @Autowired
    private TexterMsgInfoMapper texterMsgInfoMapper;

    //@Scheduled(cron="0 0/1 * * * ?")
    private void process(){    	    	
        try {        	 
        	List<TexterMsgInfo> msgs = texterMsgInfoMapper.selectList(new EntityWrapper<TexterMsgInfo>());
    		if (msgs!=null) {
    			for (TexterMsgInfo msg : msgs) {
    				if (StringUtils.isBlank(msg.getPhoneReceivedDateTime()) && msg.getExpired() == 0) {
    					String url = texterURL+"/testresult/"+texterAccount+"/"+msg.getTexterId();
    					TexterJsonResult result = ThirdPartyLoginHelper.queryTexterResult(url,texterToken);
    					if (result!=null && result.getResult()!=null) {
    						msg.setContent(result.getResult().getContent());
    						msg.setExpirationDate(result.getExpirationDate());
    						msg.setExpired(1);
    						msg.setMccMnc(result.getMccMnc());
    						msg.setPhoneReceivedDateTime(result.getResult().getPhoneReceivedDateTime());
    						msg.setRequestDate(result.getRequestDate());
    						msg.setResultReceivedDateTime(result.getResult().getResultReceivedDateTime());
    						msg.setSender(result.getResult().getSender());
    						msg.setServiceCenter(result.getResult().getServiceCenter());
    						msg.setStatus(result.getStatus());
    						msg.setStatusCode(result.getStatusCode());
    						msg.setSyncedWithNTP(result.getResult().isSyncedWithNTP());
    						texterMsgInfoMapper.updateById(msg);
    					}else {
    						//消息已经过期1个小时将不再去查询
							if (System.currentTimeMillis()-msg.getExpirdTime()>Integer.parseInt(texterMsgExpireInMin.trim())*60*1000) {
								msg.setExpired(1);
								texterMsgInfoMapper.updateById(msg);
							}
						}    					
    				}
    				
    				//detele msg according delete configurate
    				if (System.currentTimeMillis()-msg.getExpirdTime()>Integer.parseInt(texterMsgDeleteInDay.trim())*24*60*60*1000) {
						texterMsgInfoMapper.deleteById(msg.getId());
					}
    			}    			    			
    		}   					
		} catch (Exception e) {
			log.error("QueryTexterResultTask error", e);
		}
        
        
    }

	
    /**
     * @Description: long类型生成没有符号的日期格式
     *
     * @param lo 日期毫秒数
     * @return String yyyyMMddHHmmss
     */
    public static String getLongToDate(long lo){
        Date de = new Date(lo);
        SimpleDateFormat sd = new SimpleDateFormat("yyyyMM");
        return sd.format(de);
    }

}
