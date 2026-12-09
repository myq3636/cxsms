package com.liugh.entity;

import java.io.Serializable;

import com.baomidou.mybatisplus.annotations.TableField;
import com.baomidou.mybatisplus.annotations.TableId;
import com.baomidou.mybatisplus.activerecord.Model;
import com.baomidou.mybatisplus.annotations.TableName;
import com.baomidou.mybatisplus.enums.IdType;
import com.liugh.util.QuotaManagerUtil;


@TableName("template_value_content")
public class TemplateValueContent extends Model<TemplateValueContent> implements Comparable{

    private static final long serialVersionUID = 1L;
    @TableId(value = "id", type = IdType.AUTO)
    private Integer id;
    private String contentkey;
    private String content;
    private String language;
    //0=未使用，1=正在使用，2=已失败。
    private Integer tcstatus;
    private String unicodecontent;
    private String createtime;
    private String comment;
    
    @Override
    protected Serializable pkVal() {
        return this.id;
    }
    
	public Integer getId() {
		return id;
	}

	public String getContentkey() {
		return contentkey;
	}

	public void setContentkey(String contentkey) {
		this.contentkey = contentkey;
	}

	public String getContent() {
		return content;
	}

	public void setContent(String content) {
		this.content = content;
	}

	public void setId(Integer id) {
		this.id = id;
	}

	public Integer getTcstatus() {
		return tcstatus;
	}

	public void setTcstatus(Integer tcstatus) {
		this.tcstatus = tcstatus;
	}

	public String getLanguage() {
		return language;
	}

	public void setLanguage(String language) {
		this.language = language;
	}
	
	

	public String getUnicodecontent() {
		return unicodecontent;
	}

	public void setUnicodecontent(String unicodecontent) {
		this.unicodecontent = unicodecontent;
	}
	
	

	public String getCreatetime() {
		return createtime;
	}

	public void setCreatetime(String createtime) {
		this.createtime = createtime;
	}

	public String getComment() {
		return comment;
	}

	public void setComment(String comment) {
		this.comment = comment;
	}

	@Override
	public String toString() {
		return "TemplateValueContent [id=" + id + ", contentkey=" + contentkey + ", content=" + content + ", language="
				+ language + ", tcstatus=" + tcstatus + ", unicodecontent=" + unicodecontent + ", createtime="
				+ createtime + ", comment=" + comment + "]";
	}

	@Override
	public int compareTo(Object o) {
		if(o instanceof TemplateValueContent) {
			TemplateValueContent other = (TemplateValueContent)o;
			long timemark = QuotaManagerUtil.getMsFromFormatTimeWithTimeZone(this.createtime, "yyyy-MM-dd HH:mm:ss", "GMT+8");
			long othertimemark = QuotaManagerUtil.getMsFromFormatTimeWithTimeZone(other.getCreatetime(), "yyyy-MM-dd HH:mm:ss", "GMT+8");
			if(timemark-othertimemark>0) {
				return -1;
			}else {
				return 1;
			}
		}
		return 0;
	}

	
	
	
	    
}
