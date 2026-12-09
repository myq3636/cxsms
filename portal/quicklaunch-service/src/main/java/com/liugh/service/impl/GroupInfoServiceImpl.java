package com.liugh.service.impl;

import com.liugh.entity.GroupInfo;
import com.liugh.mapper.GroupInfoMapper;
import com.liugh.service.IGroupInfoService;
import com.liugh.service.entity.GroupResponse;
import com.baomidou.mybatisplus.mapper.EntityWrapper;
import com.baomidou.mybatisplus.service.impl.ServiceImpl;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author liugh123
 * @since 2019-01-11
 */
@Service
public class GroupInfoServiceImpl extends ServiceImpl<GroupInfoMapper, GroupInfo> implements IGroupInfoService {
	public Map<String, Object> queryGroupList(){
		List<GroupInfo> groupList = new ArrayList<GroupInfo>();
		groupList = this.selectList(new EntityWrapper<GroupInfo>());
        
        if (null == groupList || groupList.isEmpty()) {
        	Map<String, Object> result = null;
	        return result;
        }else{
        	List<GroupResponse> resList = new ArrayList<GroupResponse>();
        	for (GroupInfo group : groupList){
        		GroupResponse res = new GroupResponse();
    			res.setId(group.getId());
    			res.setGroupName(group.getGroupName());
    			resList.add(res);
        	}
			Map<String, Object> result = new HashMap<>();
			result.put("groups", resList);
	        return result;
        }
	}
}
