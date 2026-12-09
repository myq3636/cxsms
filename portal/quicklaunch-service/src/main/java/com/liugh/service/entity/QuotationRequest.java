package com.liugh.service.entity;

import java.io.Serializable;

import lombok.Data;

import com.baomidou.mybatisplus.annotations.TableField;
import com.baomidou.mybatisplus.annotations.TableId;
import com.baomidou.mybatisplus.activerecord.Model;
import com.baomidou.mybatisplus.annotations.TableName;
import com.baomidou.mybatisplus.enums.IdType;


/**
 * <p>
 * 
 * </p>
 *
 * @author liugh123
 * @since 2019-06-03
 */
@Data
public class QuotationRequest{

    private Integer id;
    private Integer customer;//c ssid
    private Integer dc;// v ssid
    private Integer margin;
    private Integer ratio;
    private String cost;
    private String price;
    private String country;//sn
    private String countryCode;
    private String prefix;
    
    
}
