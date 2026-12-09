package com.liugh.service;


import java.util.List;

import com.liugh.entity.AdminInfo;
import com.liugh.entity.VendorRPRecord;
import com.liugh.service.entity.VendorRPRecordResponse;
import com.baomidou.mybatisplus.service.IService;


public interface IVendorRPService extends IService<VendorRPRecord> {

	public List<VendorRPRecordResponse> findList();
	public boolean insertVendorRPRecord(AdminInfo admin, String prefix, String ossid, String rssid, String rpssid, String comment) throws Exception;
	public boolean delVendorRPRecord(int id) throws Exception;
}
