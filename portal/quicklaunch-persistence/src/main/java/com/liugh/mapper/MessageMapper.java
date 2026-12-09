package com.liugh.mapper;

import com.liugh.entity.Message;
import com.baomidou.mybatisplus.mapper.BaseMapper;

/**
 * <p>
 *  Mapper 接口
 * </p>
 *
 * @author liugh123
 * @since 2019-01-02
 */
public interface MessageMapper extends BaseMapper<Message> {

	void deleteMessageTask(long expiredTime);
}
