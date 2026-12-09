package com.liugh.service.util;

import java.io.StringWriter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.xml.bind.JAXBContext;
import javax.xml.bind.Marshaller;

import org.apache.commons.lang3.StringUtils;

import lombok.extern.log4j.Log4j;

import com.alibaba.fastjson.JSONObject;
import com.liugh.service.entity.GmmsMessage;
import com.liugh.service.entity.JxMessage;
import com.liugh.service.entity.JxSubMessage;
import com.liugh.service.entity.JxToken;

@Log4j
public class XmlGeneratorUtil {

	public static String createXml(String productToken, GmmsMessage message, int batch, int counts) {
        try {
        	StringWriter sw = new StringWriter();
        	 JxMessage jxMessage = new JxMessage();
        	 JxSubMessage jxSubMessage = new JxSubMessage();
        	 JxToken token = new JxToken();
        	 token.setPRODUCTTOKEN(productToken);
        	 jxSubMessage.setDCS(GmmsMessage.AIC_CS_UCS2.equals(message.getContentType())?"8":"0");
        	 jxSubMessage.setFROM(message.getSenderAddress());
        	 jxSubMessage.setBODY(message.getTextContent());
        	 jxSubMessage.setTO(message.getRecipientAddress());
        	 if (message.getOutMsgID() == null) {
        		 String commonMsgID = MessageIdGenerator.generateCommonStringID(batch, counts);
				message.setOutMsgID(commonMsgID);
			 }
        	 if(StringUtils.isNotBlank(message.getRssid())){
        		 jxSubMessage.setRssid(message.getRssid());
        	 }
        	 jxSubMessage.setREFERENCE(message.getOutMsgID());
        	 jxMessage.setAUTHENTICATION(token);
        	 List<JxSubMessage> messages = new ArrayList<>();
        	 messages.add(jxSubMessage);
        	 jxMessage.setMSG(messages);
             JAXBContext jAXBContext = JAXBContext.newInstance(jxMessage.getClass());
             Marshaller marshaller = jAXBContext.createMarshaller();
             marshaller.marshal(jxMessage, sw); 
            return sw.toString();

        } catch (Exception ex) {
        	log.error("create xml exception!", ex);
            return null;
        } 
    }
	
	public static String createJson(String productToken, GmmsMessage message, int batch, int counts) {
        try {
        	/*{ 
        	    "AUTHENTICATION": { 
        	        "PRODUCTTOKEN": "<product token>"
        	    }, 
        	    "MSG": [ 
        	        { 
        	            "FROM": "SenderName", 
        	            "TO": "00447911123456", 
        	            "DCS": 8, 
        	                            "REFERENCE": "234342343252",
        	            "BODY": "中文测试消息"
        	        }
        	    ]
        	}*/

        	Map<String, Object> jsonContent = new HashMap<String, Object>();
        	Map<String, Object> token = new HashMap<String, Object>();
        	token.put("PRODUCTTOKEN", productToken);
        	Map<String, Object> msg = new HashMap<String, Object>();
        	msg.put("FROM", message.getSenderAddress());
        	msg.put("TO", message.getRecipientAddress());
        	msg.put("DCS", GmmsMessage.AIC_CS_UCS2.equals(message.getContentType())?"8":"0");
        	msg.put("BODY", message.getTextContent());
        	List<Map<String, Object>> list = new ArrayList();
        	list.add(msg);
        	jsonContent.put("MSG", list);        	
        	jsonContent.put("AUTHENTICATION", token);        	
            return JSONObject.toJSONString(jsonContent);

        } catch (Exception ex) {
        	log.error("create xml exception!", ex);
            return null;
        } 
    }
	
	public static void main(String[] args) {
		Map<String, Object> jsonContent = new HashMap<String, Object>();
		Map<String, Object> token = new HashMap<String, Object>();
    	token.put("PRODUCTTOKEN", "1234");
    	Map<String, Object> msg = new HashMap<String, Object>();
    	msg.put("FROM", "123445");
    	msg.put("TO", "12445ddd");
    	msg.put("DCS", 8);
    	msg.put("BODY", "123455ffttttttt");
    	List<Map<String, Object>> list = new ArrayList();
    	list.add(msg);
    	jsonContent.put("MSG", list);
    	jsonContent.put("AUTHENTICATION", token); 
    	System.out.println(JSONObject.toJSONString(jsonContent));
	}
}
