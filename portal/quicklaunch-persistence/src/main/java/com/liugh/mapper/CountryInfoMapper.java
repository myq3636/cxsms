package com.liugh.mapper;

import java.util.List;

import com.liugh.entity.CountryInfo;
import com.baomidou.mybatisplus.mapper.BaseMapper;

/**
 * <p>
 *  Mapper 接口
 * </p>
 *
 * @author liugh123
 * @since 2019-04-30
 */
public interface CountryInfoMapper extends BaseMapper<CountryInfo> {

	public List<CountryInfo> selectCountryList();
	public CountryInfo selectCountryByCountryCode(String countryCode);
	public List<CountryInfo> selectCountryListBySN(String sn);
}
