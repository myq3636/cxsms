package com.liugh.entity;

import java.io.Serializable;

import org.apache.commons.lang3.StringUtils;

import com.baomidou.mybatisplus.annotations.TableId;
import com.baomidou.mybatisplus.activerecord.Model;
import com.baomidou.mybatisplus.annotations.TableName;
import com.baomidou.mybatisplus.enums.IdType;


@TableName("cm_template_content")
public class CMTemplateContent extends Model<CMTemplateContent> implements Comparable {

    private static final long serialVersionUID = 1L;
    @TableId(value = "id", type = IdType.AUTO)
    private Integer id;
    private String tmkey;
    private String name;
    private String language;
    //low=RED，med=Yellow，high=Green。
    //RED代表低质量，Yellow代表中质量，Green代表高质量
    private String score;
    private String facebookid;
    private String createtime;
    private String comment;
    private String owner;
    private String updatetime;
    //0=未使用，1=正在使用，2=已失败。
    private Integer tcstatus; 
    
    @Override
    protected Serializable pkVal() {
        return this.id;
    }
    
	public Integer getId() {
		return id;
	}

	public String getName() {
		return name;
	}

	public void setName(String name) {
		this.name = name;
	}

	public String getLanguage() {
		return language;
	}

	public void setLanguage(String language) {
		this.language = language;
	}

	public String getScore() {
		return score;
	}

	public void setScore(String score) {
		this.score = score;
	}

	public String getComment() {
		return comment;
	}

	public void setComment(String comment) {
		this.comment = comment;
	}

	public String getOwner() {
		return owner;
	}

	public void setOwner(String owner) {
		this.owner = owner;
	}

	public String getFacebookid() {
		return facebookid;
	}

	public void setFacebookid(String facebookid) {
		this.facebookid = facebookid;
	}

	public String getCreatetime() {
		return createtime;
	}

	public void setCreatetime(String createtime) {
		this.createtime = createtime;
	}

	public String getUpdatetime() {
		return updatetime;
	}

	public void setUpdatetime(String updatetime) {
		this.updatetime = updatetime;
	}

	public Integer getTcstatus() {
		return tcstatus;
	}

	public void setTcstatus(Integer tcstatus) {
		this.tcstatus = tcstatus;
	}

	public String getTmkey() {
		return tmkey;
	}

	public void setTmkey(String tmkey) {
		this.tmkey = tmkey;
	}

	@Override
	public int compareTo(Object o) {
		CMTemplateContent other = (CMTemplateContent)o;
		if(StringUtils.isNoneBlank(this.createtime)&& StringUtils.isNoneBlank(other.getCreatetime())) {
			if(this.createtime.compareTo(other.getCreatetime())>0) {
				return -1;
			}else if(this.createtime.compareTo(other.getCreatetime())<0) {
				return 1;
			}else if(this.createtime.compareTo(other.getCreatetime())==0) {
				return this.name.compareTo(other.getName());
			}
		}
		return 0;
	}

	
	
	    
}
