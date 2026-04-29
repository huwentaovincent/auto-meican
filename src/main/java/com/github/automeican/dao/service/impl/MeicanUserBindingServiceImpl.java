package com.github.automeican.dao.service.impl;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.github.automeican.dao.entity.MeicanUserBinding;
import com.github.automeican.dao.mapper.MeicanUserBindingMapper;
import com.github.automeican.dao.service.IMeicanUserBindingService;
import org.springframework.stereotype.Service;

@Service
public class MeicanUserBindingServiceImpl extends ServiceImpl<MeicanUserBindingMapper, MeicanUserBinding> implements IMeicanUserBindingService {
}
