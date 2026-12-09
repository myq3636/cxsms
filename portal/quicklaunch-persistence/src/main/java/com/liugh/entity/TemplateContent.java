package com.liugh.entity;

import java.io.Serializable;

import com.baomidou.mybatisplus.annotations.TableField;
import com.baomidou.mybatisplus.annotations.TableId;
import com.baomidou.mybatisplus.activerecord.Model;
import com.baomidou.mybatisplus.annotations.TableName;
import com.baomidou.mybatisplus.enums.IdType;


@TableName("template_content")
public class TemplateContent extends Model<TemplateContent> {

    private static final long serialVersionUID = 1L;
    @TableId(value = "id", type = IdType.AUTO)
    private Integer id;
    private String contentkey;
    private String content;
    private String language;
    //0=未使用，1=正在使用，2=已失败。
    private Integer tcstatus;
    private String unicodecontent;    
    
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

	@Override
	public String toString() {
		return "TemplateContent [id=" + id + ", contentkey=" + contentkey + ", content=" + content + ", language="
				+ language + ", tcstatus=" + tcstatus + ", unicodecontent=" + unicodecontent + "]";
	}

	
	
	    
}
