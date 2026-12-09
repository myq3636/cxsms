layui.config({
    base: '../scripts/' 
}).extend({
    formSelects: 'formSelects-v4'
});


layui.use(['layer','table', 'formSelects','form'], function() {
    var form = layui.form;
    var formSelects = layui.formSelects;
	
	var vendorName = localStorage.getItem('vendorName');
	var caJson = localStorage.getItem('ca');
	var usJson = localStorage.getItem('us');
	var ca = JSON.parse(caJson);
	var us = JSON.parse(usJson);
	console.log('ca', caJson);
	userAppendTrs();
	
	function userAppendTrs() {
        var trs = '';
        $('.unit-list').empty();        
            trs += '<tr>' +
                '<td>' + 1 + '</td>' +
                '<td>America</td>' +
                '<td>' + us.ounit + '</td>' +
                '<td>' + vendorName + '</td>' +
				'<td>' + us.runit + '</td>' +				
                '</tr>'
			trs += '<tr>' +
                '<td>' + 2 + '</td>' +
                '<td>Canada</td>' +
                '<td>' + ca.ounit + '</td>' +
                '<td>' + vendorName + '</td>' +
				'<td>' + ca.runit + '</td>' +				
                '</tr>'
				
        $('.unit-list').append(trs);
    }
	
    

})