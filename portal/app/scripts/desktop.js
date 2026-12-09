function initData() {
    console.log('vvvvvvvvvvv', sessionStorage.getItem('token'))
    var nickname = getQueryString('nickname'),
        userType = localStorage.getItem('userType');
    var user1 = localStorage.getItem('username');
    console.log('username', user1); 
    $('#userName').text(nickname);
    if (userType === '1') {
        var li = '<li class="home">'+
                    '<a href="javascript:;">'+
                        '<i class="iconfont">&#xe842;</i>'+
                        '<cite>消息管理</cite>'+
                        '<i class="iconfont nav_right">&#xe697;</i>'+
                    '</a>'+
                    '<ul class="sub-menu" style="display: block;">'+
                        '<li>'+
						'<a _href="./message-push.html">'+
							'<i class="iconfont">&#xe6a7;</i>'+
							'<cite>发送消息</cite>'+
						'</a>'+
						'</li>'+
						'<li>'+
							'<a _href="./historical-message.html">'+
								'<i class="iconfont">&#xe6a7;</i>'+
								'<cite>消息查询</cite>'+
							'</a>'+
						'</li>'+
						'<li>'+
							'<a _href="./daily-report.html">'+
								'<i class="iconfont">&#xe6a7;</i>'+
								'<cite>消息统计查询</cite>'+
							'</a>'+
						'</li>'+
						'<li>'+
							'<a _href="./sms-cdr.html">'+
								'<i class="iconfont">&#xe6a7;</i>'+
								'<cite>消息详单查询</cite>'+
							'</a>'+
						'</li>'+
						'<li>'+
							'<a _href="./charge.html">'+
								'<i class="iconfont">&#xe6a7;</i>'+
								'<cite>充值记录查询</cite>'+
							'</a>'+
						'</li>'+
						'<li>'+
							'<a _href="./op-success.html">'+
								'<i class="iconfont">&#xe6a7;</i>'+
								'<cite>运营商级别成功率统计</cite>'+
							'</a>'+
						'</li>'+
						'<li>'+
							'<a _href="./province-success.html">'+
								'<i class="iconfont">&#xe6a7;</i>'+
								'<cite>省级别成功率统计</cite>'+
							'</a>'+
						'</li>'+
                    '</ul>'+
                '</li>'+
		            
		        '<li>' +
                      '<a _href="../html/super-admin.html">' +
                      '<i class="iconfont">&#xe723;</i>' +
                      '<cite>注册审批</cite>' +
                      '</a>' +
                  '</li>'+
                  '<li>' +
                      '<a _href="../html/quotation.html">' +
                      '<i class="iconfont">&#xe723;</i>' +
                      '<cite>报价管理</cite>' +
                      '</a>' +
                  '</li>'+
                  '<li>'+
                      '<a _href="./billing-file-upload.html">'+
                      '<i class="iconfont">&#xe6a7;</i>'+
                      '<cite>CRM文件上传</cite>'+
                      '</a>'+
                  '</li>'+
                  '<li>' +
                      '<a _href="../html/unit-price.html">' +
                      '<i class="iconfont">&#xe723;</i>' +
                      '<cite>单价管理</cite>' +
                      '</a>' +
                  '</li>'+
				  '<li>' +
                      '<a _href="../html/routing-v2.html">' +
                      '<i class="iconfont">&#xe723;</i>' +
                      '<cite>路由管理</cite>' +
                      '</a>' +
                  '</li>'+
                  '<li>' +
                      '<a _href="../html/number-routing-v2.html">' +
                      '<i class="iconfont">&#xe723;</i>' +
                      '<cite>号码路由</cite>' +
                      '</a>' +
                  '</li>'+
                  '<li>' +
                      '<a _href="../html/vendor-rp.html">' +
                      '<i class="iconfont">&#xe723;</i>' +
                      '<cite>通道失败替换</cite>' +
                      '</a>' +
                  '</li>'+
                  '<li>' +
                        '<a _href="../html/welcome.html">' +
                        '<i class="iconfont">&#xe68e;</i>' +
                        '<cite>消息统计</cite>' +
                        '</a>' +
                        '</li>'+
                  '<li>' +
                        '<a _href="../html/user-list.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>消息状态管理</cite>' +
                        '</a>' +
                        '</li>'+
				  '<li>' +
                        '<a _href="../html/sms-logging.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>消息logging查询</cite>' +
                        '</a>' +
                        '</li>'+
                    '<li>' +
                        '<a _href="../html/sms-sender.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>TopSender详情</cite>' +
                        '</a>' +
                        '</li>'+
                     '<li>' +
                        '<a _href="../html/template-content.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>模版替换</cite>' +
                        '</a>' +
                        '</li>'+
                     '<li>' +
                        '<a _href="../html/template-value-content.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>模版替换记录表</cite>' +
                        '</a>' +
                        '</li>'+
                     '<li>' +
                        '<a _href="../html/cm-content-template.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>CM模版替换</cite>' +
                        '</a>' +
                        '</li>'+
                    '<li>' +
                    '<a _href="../html/sms-download.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>消息文件下载</cite>' +
                        '</a>' +
                        '</li>'+

                      '<li>' +
                    '<a _href="../html/sms-detail-download.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>消息详情文件下载</cite>' +
                        '</a>' +
                        '</li>'+

					'<li>' +
                        '<a _href="../html/enum-query.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>号码归属地查询</cite>' +
                        '</a>' +
                        '</li>'+
                        '<li>' +
                        '<a _href="../html/phone-verify.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>号码有效性查询</cite>' +
                        '</a>' +
                        '</li>'+
                        '<li>' +
                        '<a _href="../html/whitelist.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>号码白名单</cite>' +
                        '</a>' +
                        '</li>'+
                  '<li>' +
                        '<a _href="../html/version-control.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>成功率统计</cite>' +
                        '</a>' +
                        '</li>'+
					'<li>' +                       
                        '<a _href="../html/texter.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>Texter</cite>' +
                        '</a>' +
                        '</li>'+
					'<li>'+
							'<a _href="./monitor-system.html">'+
								'<i class="iconfont">&#xe6a7;</i>'+
								'<cite>系统cdr文件积压</cite>'+
							'</a>'+
						'</li>'+
                    '<li>'+
                        '<a _href="../html/monitor-chart-gateway.html">'+
                        '<i class="iconfont">&#xe6a7;</i>'+
                        '<cite>网关性能监控</cite>'+
                        '</a>'+
                    '</li>'+
                    '<li>'+
                        '<a _href="../html/monitor-chart-gateway-ssid.html">'+
                        '<i class="iconfont">&#xe6a7;</i>'+
                        '<cite>客户/通道监控</cite>'+
                        '</a>'+
                    '</li>'+
                        '<li>' +
                        '<a _href="../html/monitor-chart-base.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>监控消息图表</cite>' +
                        '</a>' +
                        '</li>'+
                        '<li>' +
                        '<a _href="../html/monitor-chart-top20.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>Top20客户监控图表</cite>' +
                        '</a>' +
                        '</li>'+
                        '<li>' +
                        '<a _href="../html/monitor-chart-advance.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>监控消息实时延迟图表</cite>' +
                        '</a>' +
                        '</li>'+
                       '<li>' +
                        '<a _href="../html/monitors-cr-chart.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>CR监控消息图表</cite>' +
                        '</a>' +
                        '</li>'+ 
                        '<li>'+
    '<a _href="./monitor-topsender-chart.html">'+
        '<i class="iconfont">&#xe6a7;</i>'+
        '<cite>Topsender对比监控图</cite>'+
    '</a>'+
'</li>'+
                        '<li>' +
                        '<a _href="../html/monitor-chart-mo.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>MO监控图表</cite>' +
                        '</a>' +
                        '</li>'+
                          '<li>' +
                           '<a href="javascript:;">'+
                        '<i class="iconfont">&#xe842;</i>'+
                        '<cite>sender管理</cite>'+
                        '<i class="iconfont nav_right">&#xe697;</i>'+
                                '</a>'+
                               '<ul class="sub-menu" style="display: block;">'+
                        '<li>' +
                        '<a _href="../html/sender-whitelist.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>sender白名单</cite>' +
                        '</a>' +
                        '</li>'+
                         '<li>' +
                        '<a _href="../html/sender-blacklist.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>sender黑名单</cite>' +
                        '</a>' +
                        '</li>'+
                        '<li>' +
                        '<a _href="../html/sender-upload-whitelist.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>上传新加坡名单文件</cite>' +
                        '</a>' +
                        '</li>'+
                          '<li>' +
                        '<a _href="../html/ssir-sync-log.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>爱尔兰sender文件管理</cite>' +
                        '</a>' +
                        '</li>'+
                         '</ul>'+
                         '</li>'+
                          '<li>' +
                           '<a href="javascript:;">'+
                        '<i class="iconfont">&#xe842;</i>'+
                        '<cite>内容管理</cite>'+
                        '<i class="iconfont nav_right">&#xe697;</i>'+
                                '</a>'+
                               '<ul class="sub-menu" style="display: block;">'+
                         '<li>' +
                        '<a _href="../html/content-blacklist.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>内容黑名单</cite>' +
                        '</a>' +
                        '</li>'+
                        '</ul>'+
                         '</li>'
						
	    
        $('#nav').append(li);
		var wel = '<iframe tab-id="1" src="./message-push.html" frameborder="0" scrolling="yes" class="x-iframe"></iframe>'
		$('#welcome').append(wel);
    }
	if (userType === '0') {
           if(user1.startsWith("JXPortal")){
             var li =   '<li class="home">'+
                    '<a href="javascript:;">'+
                        '<i class="iconfont">&#xe842;</i>'+
                        '<cite>Message Management</cite>'+
                        '<i class="iconfont nav_right">&#xe697;</i>'+
                    '</a>'+
                    '<ul class="sub-menu" style="display: block;">'+
                        '<li>'+
                                                '<a _href="./message-push-en.html">'+
                                                        '<i class="iconfont">&#xe6a7;</i>'+
                                                        '<cite>Message Push</cite>'+
                                                '</a>'+
                                                '</li>'+
                                                '<li>'+
                                                        '<a _href="./historical-message-en.html">'+
                                                                '<i class="iconfont">&#xe6a7;</i>'+
                                                                '<cite>Message Status</cite>'+
                                                        '</a>'+
                                                '</li>'+
                   '</ul>'+
                '</li>'
               $('#nav').append(li);
                var wel = '<iframe tab-id="1" src="./message-push-en.html" frameborder="0" scrolling="yes" class="x-iframe"></iframe>'
                $('#welcome').append(wel);
        }else{
           var li =   '<li class="home">'+
                    '<a href="javascript:;">'+
                        '<i class="iconfont">&#xe842;</i>'+
                        '<cite>消息管理</cite>'+
                        '<i class="iconfont nav_right">&#xe697;</i>'+
                    '</a>'+
                    '<ul class="sub-menu" style="display: block;">'+
                        '<li>'+
						'<a _href="./message-push.html">'+
							'<i class="iconfont">&#xe6a7;</i>'+
							'<cite>发送消息</cite>'+
						'</a>'+
						'</li>';
                        var li1='';
                        if(user1.startsWith("test")){
                            li1='<li>'+
                                                        '<a _href="./message-push-content.html">'+
                                                                '<i class="iconfont">&#xe6a7;</i>'+
                                                                '<cite>内容文件发送</cite>'+
                                                        '</a>'+
                                                '</li>';
                        }
					var li2=	'<li>'+
							'<a _href="./historical-message.html">'+
								'<i class="iconfont">&#xe6a7;</i>'+
								'<cite>消息查询</cite>'+
							'</a>'+
						'</li>'+
						'<li>'+
							'<a _href="./daily-report.html">'+
								'<i class="iconfont">&#xe6a7;</i>'+
								'<cite>消息统计查询</cite>'+
							'</a>'+
						'</li>'+
						'<li>'+
							'<a _href="./sms-cdr.html">'+
								'<i class="iconfont">&#xe6a7;</i>'+
								'<cite>消息详单查询</cite>'+
							'</a>'+
						'</li>'+
						'<li>'+
							'<a _href="./charge.html">'+
								'<i class="iconfont">&#xe6a7;</i>'+
								'<cite>充值记录查询</cite>'+
							'</a>'+
						'</li>'+
						'<li>'+
							'<a _href="./op-success.html">'+
								'<i class="iconfont">&#xe6a7;</i>'+
								'<cite>运营商级别成功率统计</cite>'+
							'</a>'+
						'</li>'+
						'<li>'+
							'<a _href="./province-success.html">'+
								'<i class="iconfont">&#xe6a7;</i>'+
								'<cite>省级别成功率统计</cite>'+
							'</a>'+
						'</li>'+						
                    '</ul>'+
                '</li>'							    
        $('#nav').append(li).append(li1).append(li2);
		var wel = '<iframe tab-id="1" src="./message-push.html" frameborder="0" scrolling="yes" class="x-iframe"></iframe>'
		$('#welcome').append(wel);
    }}
	
	if (userType === '2') {
        var li = '<li>'+
                        '<a _href="../html/monitor-chart-base.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>监控消息图表</cite>' +
                        '</a>' +
                        '</li>'+
                        '<li>' +
                        '<a _href="../html/monitor-chart-top20.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>Top20客户监控图表</cite>' +
                        '</a>' +
                        '</li>'+
                        '<li>' +
                        '<a _href="../html/monitor-chart-advance.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>监控消息实时延迟图表</cite>' +
                        '</a>' +
                        '</li>'+
                                            '<li>'+
    '<a _href="./monitor-topsender-chart.html">'+
        '<i class="iconfont">&#xe6a7;</i>'+
        '<cite>Topsender对比监控图</cite>'+
    '</a>'+             
'</li>'+
                        '<li>' +
                        '<a _href="../html/monitors-cr-chart.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>CR监控消息图表</cite>' +
                        '</a>' +
                        '</li>'+
                   '<li>' +
                        '<a _href="../html/monitor-chart-mo.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>MO监控图表</cite>' +
                        '</a>' +
                        '</li>'+
                   '<li>' +
                      '<a _href="../html/routing-v2.html">' +
                      '<i class="iconfont">&#xe723;</i>' +
                      '<cite>路由管理</cite>' +
                      '</a>' +
                  '</li>'+
                  '<li>' +
                      '<a _href="../html/number-routing-v2.html">' +
                      '<i class="iconfont">&#xe723;</i>' +
                      '<cite>号码路由</cite>' +
                      '</a>' +
                  '</li>';

                 var li2 = '<li>' +
                      '<a _href="../html/vendor-rp-noc.html">' +
                      '<i class="iconfont">&#xe723;</i>' +
                      '<cite>通道失败替换</cite>' +
                      '</a>' +
                  '</li>';
                 if(user1 === 'monitor_amber'){
                   li2 = '<li>' +
                      '<a _href="../html/vendor-rp.html">' +
                      '<i class="iconfont">&#xe723;</i>' +
                      '<cite>通道失败替换</cite>' +
                      '</a>' +
                  '</li>';
                  }
                  var li3 = '<li>' +
                        '<a _href="../html/welcome.html">' +
                        '<i class="iconfont">&#xe68e;</i>' +
                        '<cite>消息统计</cite>' +
                        '</a>' +
                        '</li>'+
                  '<li>' +
                        '<a _href="../html/user-list.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>消息状态管理</cite>' +
                        '</a>' +
                        '</li>'+
                  '<li>' +
                  '<a _href="../html/sms-logging.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>消息logging查询</cite>' +
                        '</a>' +
                        '</li>'+
                        '<li>' +
                        '<a _href="../html/sms-sender.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>TopSender详情</cite>' +
                        '</a>' +
                        '</li>'+
                        '<li>' +
                        '<a _href="../html/template-content.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>模版替换</cite>' +
                        '</a>' +
                        '</li>'+
                        '<li>' +
                        '<a _href="../html/template-value-content.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>模版替换记录表</cite>' +
                        '</a>' +
                        '</li>'+
                        '<li>' +
                        '<a _href="../html/cm-content-template.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>CM模版替换</cite>' +
                        '</a>' +
                        '</li>'+
                        '<li>' +
                        '<a _href="../html/sms-download.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>消息文件下载</cite>' +
                        '</a>' +
                        '</li>'+
					'<li>' +
                        '<a _href="../html/enum-query.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>号码归属地查询</cite>' +
                        '</a>' +
                        '</li>'+
                        '<li>' +
                        '<a _href="../html/phone-verify.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>号码有效性查询</cite>' +
                        '</a>' +
                        '</li>'+
                        '<li>' +
                        '<a _href="../html/whitelist.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>号码白名单</cite>' +
                        '</a>' +
                        '</li>'+
                        '<li>' +
                           '<a href="javascript:;">'+
                        '<i class="iconfont">&#xe842;</i>'+
                        '<cite>sender管理</cite>'+
                        '<i class="iconfont nav_right">&#xe697;</i>'+
                                '</a>'+
                               '<ul class="sub-menu" style="display: none;">'+
                        '<li>' +
                        '<a _href="../html/sender-whitelist-noc.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>sender白名单</cite>' +
                        '</a>' +
                        '</li>'+
                         '<li>' +
                        '<a _href="../html/sender-blacklist-noc.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>sender黑名单</cite>' +
                        '</a>' +
                        '</li>'+
                        '<li>' +
                        '<a _href="../html/sender-upload-whitelist.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>上传新加坡名单文件</cite>' +
                        '</a>' +
                        '</li>'+
                         '<li>' +
                        '<a _href="../html/ssir-sync-log.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>爱尔兰sender文件管理</cite>' +
                        '</a>' +
                        '</li>'+
                         '</ul>'+
                         '</li>'+
                          '<li>' +
                           '<a href="javascript:;">'+
                        '<i class="iconfont">&#xe842;</i>'+
                        '<cite>内容管理</cite>'+
                        '<i class="iconfont nav_right">&#xe697;</i>'+
                                '</a>'+
                               '<ul class="sub-menu" style="display: block;">'+
                         '<li>' +
                        '<a _href="../html/content-blacklist-noc.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>内容黑名单</cite>' +
                        '</a>' +
                        '</li>'+
                        '</ul>'+
                         '</li>'+
                  '<li>' +
                        '<a _href="../html/version-control.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>成功率统计</cite>' +
                        '</a>' +
                  '</li>'+

                        '<li>' +
                      '<a _href="../html/super-admin-noc.html">' +
                      '<i class="iconfont">&#xe723;</i>' +
                      '<cite>预付费客户余额</cite>' +
                      '</a>' +
                  '</li>'+
                   '<li>'+
                        '<a _href="./monitor-system.html">'+
                        '<i class="iconfont">&#xe6a7;</i>'+
                        '<cite>系统cdr文件积压</cite>'+
                        '</a>'+
                   '</li>'+
                    '<li>'+
                        '<a _href="../html/monitor-chart-gateway.html">'+
                        '<i class="iconfont">&#xe6a7;</i>'+
                        '<cite>网关性能监控</cite>'+
                        '</a>'+
                    '</li>'+
                    '<li>'+
                        '<a _href="../html/monitor-chart-gateway-ssid.html">'+
                        '<i class="iconfont">&#xe6a7;</i>'+
                        '<cite>客户/通道监控</cite>'+
                        '</a>'+
                    '</li>';
             var li1='';
                  
	 li1= '<li>' +
	'<a _href="../html/sms-detail-download.html">' +
		'<i class="iconfont">&#xe770;</i>' +
		'<cite>消息详情文件下载</cite>' +
		'</a>' +
		'</li>'
;
        $('#nav').append(li).append(li2).append(li3).append(li1);
		var wel = '<iframe tab-id="1" src="./monitor-chart-base.html" frameborder="0" scrolling="yes" class="x-iframe"></iframe>'
		$('#welcome').append(wel);
    }

   if (userType === '6') {
        var li = '<li>'+
                        '<a _href="../html/monitor-chart-base.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>监控消息图表</cite>' +
                        '</a>' +
                        '</li>'+
                        '<li>' +
                        '<a _href="../html/monitor-chart-top20.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>Top20客户监控图表</cite>' +
                        '</a>' +
                        '</li>'+
                        '<li>' +
                        '<a _href="../html/monitor-chart-advance.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>监控消息实时延迟图表</cite>' +
                        '</a>' +
                        '</li>'+
                                            '<li>'+
    '<a _href="./monitor-topsender-chart.html">'+
        '<i class="iconfont">&#xe6a7;</i>'+
        '<cite>Topsender对比监控图</cite>'+
    '</a>'+             
'</li>'+
                        '<li>' +
                        '<a _href="../html/monitors-cr-chart.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>CR监控消息图表</cite>' +
                        '</a>' +
                        '</li>'+
                   '<li>' +
                        '<a _href="../html/monitor-chart-mo.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>MO监控图表</cite>' +
                        '</a>' +
                        '</li>'+
                   '<li>' +
                      '<a _href="../html/routing-v2.html">' +
                      '<i class="iconfont">&#xe723;</i>' +
                      '<cite>路由管理</cite>' +
                      '</a>' +
                  '</li>'+
                  '<li>' +
                      '<a _href="../html/number-routing-v2.html">' +
                      '<i class="iconfont">&#xe723;</i>' +
                      '<cite>号码路由</cite>' +
                      '</a>' +
                  '</li>'+
                  '<li>' +
                      '<a _href="../html/vendor-rp.html">' +
                      '<i class="iconfont">&#xe723;</i>' +
                      '<cite>通道失败替换</cite>' +
                      '</a>' +
                  '</li>'+
                  '<li>' +
                        '<a _href="../html/welcome.html">' +
                        '<i class="iconfont">&#xe68e;</i>' +
                        '<cite>消息统计</cite>' +
                        '</a>' +
                        '</li>'+
                  '<li>' +
                        '<a _href="../html/user-list.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>消息状态管理</cite>' +
                        '</a>' +
                        '</li>'+
                  '<li>' +
                  '<a _href="../html/sms-logging.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>消息logging查询</cite>' +
                        '</a>' +
                        '</li>'+
                        '<li>' +
                        '<a _href="../html/sms-sender.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>TopSender详情</cite>' +
                        '</a>' +
                        '</li>'+
                        '<li>' +
                        '<a _href="../html/template-content.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>模版替换</cite>' +
                        '</a>' +
                        '</li>'+
                        '<li>' +
                        '<a _href="../html/template-value-content.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>模版替换记录表</cite>' +
                        '</a>' +
                        '</li>'+
                        '<li>' +
                        '<a _href="../html/cm-content-template.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>CM模版替换</cite>' +
                        '</a>' +
                        '</li>'+
                        '<li>' +
                        '<a _href="../html/sms-download.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>消息文件下载</cite>' +
                        '</a>' +
                        '</li>'+
                                        '<li>' +
                        '<a _href="../html/enum-query.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>号码归属地查询</cite>' +
                        '</a>' +
                        '</li>'+
                         '<li>' +
                        '<a _href="../html/phone-verify.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>号码有效性查询</cite>' +
                        '</a>' +
                        '</li>'+
                        '<li>' +
                        '<a _href="../html/whitelist.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>号码白名单</cite>' +
                        '</a>' +
                        '</li>'+
                        '<li>' +
                           '<a href="javascript:;">'+
                        '<i class="iconfont">&#xe842;</i>'+
                        '<cite>sender管理</cite>'+
                        '<i class="iconfont nav_right">&#xe697;</i>'+
                                '</a>'+
                               '<ul class="sub-menu" style="display: none;">'+
                        '<li>' +
                        '<a _href="../html/sender-whitelist-noc.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>sender白名单</cite>' +
                        '</a>' +
                        '</li>'+
                         '<li>' +
                        '<a _href="../html/sender-blacklist-noc.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>sender黑名单</cite>' +
                        '</a>' +
                        '</li>'+
                        '<li>' +
                        '<a _href="../html/sender-upload-whitelist.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>上传新加坡名单文件</cite>' +
                        '</a>' +
                        '</li>'+
                          '<li>' +
                        '<a _href="../html/ssir-sync-log.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>爱尔兰sender文件管理</cite>' +
                        '</a>' +
                        '</li>'+
                         '</ul>'+
                         '</li>'+
                          '<li>' +
                           '<a href="javascript:;">'+
                        '<i class="iconfont">&#xe842;</i>'+
                        '<cite>内容管理</cite>'+
                        '<i class="iconfont nav_right">&#xe697;</i>'+
                                '</a>'+
                               '<ul class="sub-menu" style="display: block;">'+
                         '<li>' +
                        '<a _href="../html/content-blacklist-noc.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>内容黑名单</cite>' +
                        '</a>' +
                        '</li>'+
                        '</ul>'+
                         '</li>'+
                         
                        '<li>' +
                      '<a _href="../html/super-admin-noc.html">' +
                      '<i class="iconfont">&#xe723;</i>' +
                      '<cite>预付费客户余额</cite>' +
                      '</a>' +
                  '</li>'+
                  '<li>' +
                        '<a _href="../html/version-control.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>成功率统计</cite>' +
                        '</a>' +
                  '</li>';
             var li1='';
             if (user1 === 'monitor_amber' || user1 === 'monitor_luna' || user1 === 'monitor_Serena' || user1 === 'monitor_Ignis') {

				 li1= '<li>' +
				'<a _href="../html/sms-detail-download.html">' +
						'<i class="iconfont">&#xe770;</i>' +
						'<cite>消息详情文件下载</cite>' +
						'</a>' +
						'</li>'
                };
        $('#nav').append(li).append(li1);
                var wel = '<iframe tab-id="1" src="./monitor-chart-base.html" frameborder="0" scrolling="yes" class="x-iframe"></iframe>'
                $('#welcome').append(wel);
    }

    if (userType === '5') {
        var li = '<li>'+
                        '<a _href="../html/monitor-chart-base.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>监控消息图表</cite>' +
                        '</a>' +
                        '</li>'+
                        '<li>' +
                        '<a _href="../html/monitor-chart-top20.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>Top20客户监控图表</cite>' +
                        '</a>' +
                        '</li>'+
                        '<li>' +
                        '<a _href="../html/monitor-chart-advance.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>监控消息实时延迟图表</cite>' +
                        '</a>' +
                        '</li>'+
                                            '<li>'+
    '<a _href="./monitor-topsender-chart.html">'+
        '<i class="iconfont">&#xe6a7;</i>'+
        '<cite>Topsender对比监控图</cite>'+
    '</a>'+             
'</li>'+
                        '<li>' +
                        '<a _href="../html/monitors-cr-chart.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>CR监控消息图表</cite>' +
                        '</a>' +
                        '</li>'+ 
                   '<li>' +
                        '<a _href="../html/monitor-chart-mo.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>MO监控图表</cite>' +
                        '</a>' +
                        '</li>'+
                   '<li>' +
                      '<a _href="../html/routing-v2.html">' +
                      '<i class="iconfont">&#xe723;</i>' +
                      '<cite>路由管理</cite>' +
                      '</a>' +
                  '</li>'+
                  '<li>' +
                      '<a _href="../html/number-routing-v2.html">' +
                      '<i class="iconfont">&#xe723;</i>' +
                      '<cite>号码路由</cite>' +
                      '</a>' +
                  '</li>'+
                  '<li>' +
                      '<a _href="../html/vendor-rp.html">' +
                      '<i class="iconfont">&#xe723;</i>' +
                      '<cite>通道失败替换</cite>' +
                      '</a>' +
                  '</li>'+
                  '<li>' +
                        '<a _href="../html/welcome.html">' +
                        '<i class="iconfont">&#xe68e;</i>' +
                        '<cite>消息统计</cite>' +
                        '</a>' +
                        '</li>'+
                  '<li>' +
                        '<a _href="../html/user-list.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>消息状态管理</cite>' +
                        '</a>' +
                        '</li>'+
                  '<li>' +
                  '<a _href="../html/sms-logging.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>消息logging查询</cite>' +
                        '</a>' +
                        '</li>'+
                    '<li>' +
                        '<a _href="../html/sms-sender.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>TopSender详情</cite>' +
                        '</a>' +
                        '</li>'+
                        '<li>' +
                        '<a _href="../html/template-content.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>模版替换</cite>' +
                        '</a>' +
                        '</li>'+
                        '<li>' +
                        '<a _href="../html/template-value-content.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>模版替换记录表</cite>' +
                        '</a>' +
                        '</li>'+
                        '<li>' +
                        '<a _href="../html/cm-content-template.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>CM模版替换</cite>' +
                        '</a>' +
                        '</li>'+
                        '<li>' +
                        '<a _href="../html/sms-download.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>消息文件下载</cite>' +
                        '</a>' +
                        '</li>'+
                                        '<li>' +
                        '<a _href="../html/enum-query.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>号码归属地查询</cite>' +
                        '</a>' +
                        '</li>'+
                        '<li>' +
                        '<a _href="../html/phone-verify.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>号码有效性查询</cite>' +
                        '</a>' +
                        '</li>'+
                        '<li>' +
                        '<a _href="../html/whitelist.html">' +
                        '<i class="iconfont">&#xe770;</i>' +
                        '<cite>号码白名单</cite>' +
                        '</a>' +
                        '</li>'+
                        '<li>' +
                           '<a href="javascript:;">'+
                        '<i class="iconfont">&#xe842;</i>'+
                        '<cite>sender管理</cite>'+
                        '<i class="iconfont nav_right">&#xe697;</i>'+
                                '</a>'+
                               '<ul class="sub-menu" style="display: none;">'+
                        '<li>' +
                        '<a _href="../html/sender-whitelist-noc.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>sender白名单</cite>' +
                        '</a>' +
                        '</li>'+
                         '<li>' +
                        '<a _href="../html/sender-blacklist-noc.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>sender黑名单</cite>' +
                        '</a>' +
                        '</li>'+
                        '<li>' +
                        '<a _href="../html/sender-upload-whitelist.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>上传新加坡名单文件</cite>' +
                        '</a>' +
                        '</li>'+
                         '<li>' +
                        '<a _href="../html/ssir-sync-log.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>爱尔兰sender文件管理</cite>' +
                        '</a>' +
                        '</li>'+
                         '</ul>'+
                         '</li>'+
                          '<li>' +
                           '<a href="javascript:;">'+
                        '<i class="iconfont">&#xe842;</i>'+
                        '<cite>内容管理</cite>'+
                        '<i class="iconfont nav_right">&#xe697;</i>'+
                                '</a>'+
                               '<ul class="sub-menu" style="display: block;">'+
                         '<li>' +
                        '<a _href="../html/content-blacklist-noc.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>内容黑名单</cite>' +
                        '</a>' +
                        '</li>'+
                        '</ul>'+
                         '</li>'+
                  '<li>' +
                        '<a _href="../html/version-control.html">' +
                        '<i class="iconfont">&#xe609;</i>' +
                        '<cite>成功率统计</cite>' +
                        '</a>' +
                  '</li>'+
                   '<li>'+
                        '<a _href="./monitor-system.html">'+
                        '<i class="iconfont">&#xe6a7;</i>'+
                          '<cite>系统cdr文件积压</cite>'+
                        '</a>'+
                   '</li>'+
                    '<li>'+
                        '<a _href="../html/monitor-chart-gateway.html">'+
                        '<i class="iconfont">&#xe6a7;</i>'+
                        '<cite>网关性能监控</cite>'+
                        '</a>'+
                    '</li>'+
                    '<li>'+
                        '<a _href="../html/monitor-chart-gateway-ssid.html">'+
                        '<i class="iconfont">&#xe6a7;</i>'+
                        '<cite>客户/通道监控</cite>'+
                        '</a>'+
                    '</li>';
        $('#nav').append(li);
                var wel = '<iframe tab-id="1" src="./monitor-chart-base.html" frameborder="0" scrolling="yes" class="x-iframe"></iframe>'
                $('#welcome').append(wel);
    }
	
}
initData();

function getQueryString(name) {
    var reg = new RegExp('(^|&)' + name + '=([^&]*)(&|$)', 'i');
    var r = window.location.search.substr(1).match(reg);
    if (r != null)
        return decodeURI(r[2]);
    return null;
}

function exitLaunch() {
    layer.confirm('确认退出系统吗？', function(index) {
        location.href = '../index.html';
        layer.msg('退出成功！', {
            icon: 1
        });
    });
}
