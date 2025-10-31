/*
 * Softphone.java
 *
 * Copyright (c) 2007 Avaya Inc. All rights reserved.
 *
 * USE OR INSTALLATION OF THIS SAMPLE DEMONSTRATION SOFTWARE INDICATES THE END
 * USERS ACCEPTANCE OF THE GENERAL LICENSE TERMS AVAILABLE ON THE AVAYA WEBSITE
 * AT http://support.avaya.com/LicenseInfo/ (GENERAL LICENSE TERMS). DO NOT USE
 * THE SOFTWARE IF YOU DO NOT WISH TO BE BOUND BY THE GENERAL LICENSE TERMS. IN
 * ADDITION TO THE GENERAL LICENSE TERMS, THE FOLLOWING ADDITIONAL TERMS AND
 * RESTRICTIONS WILL TAKE PRECEDENCE AND APPLY TO THIS DEMONSTRATION SOFTWARE.
 *
 * THIS DEMONSTRATION SOFTWARE IS PROVIDED FOR THE SOLE PURPOSE OF DEMONSTRATING
 * HOW TO USE THE SOFTWARE DEVELOPMENT KIT AND MAY NOT BE USED IN A LIVE OR
 * PRODUCTION ENVIRONMENT. THIS DEMONSTRATION SOFTWARE IS PROVIDED ON AN AS IS
 * BASIS, WITHOUT ANY WARRANTIES OR REPRESENTATIONS EXPRESS, IMPLIED, OR
 * STATUTORY, INCLUDING WITHOUT LIMITATION, WARRANTIES OF QUALITY, PERFORMANCE,
 * INFRINGEMENT, MERCHANTABILITY, OR FITNESS FOR A PARTICULAR PURPOSE.
 *
 * EXCEPT FOR PERSONAL INJURY CLAIMS, WILLFUL MISCONDUCT AND END USERS VIOLATION
 * OF AVAYA OR ITS SUPPLIERS INTELLECTUAL PROPERTY RIGHTS, INCLUDING THROUGH A
 * BREACH OF THE SOFTWARE LICENSE, NEITHER AVAYA, ITS SUPPLIERS NOR END USER
 * SHALL BE LIABLE FOR (i) ANY INCIDENTAL, SPECIAL, STATUTORY, INDIRECT OR
 * CONSEQUENTIAL DAMAGES, OR FOR ANY LOSS OF PROFITS, REVENUE, OR DATA, TOLL
 * FRAUD, OR COST OF COVER AND (ii) DIRECT DAMAGES ARISING UNDER THIS AGREEMENT
 * IN EXCESS OF FIFTY DOLLARS (U.S. $50.00).
 *
 * To the extent there is a conflict between the General License Terms, your
 * Customer Sales Agreement and the terms and restrictions set forth herein, the
 * terms and restrictions set forth herein shall prevail solely for this Utility
 * Demonstration Software.
 */

package com.example.jtapi_develop.dmcc;

import java.io.FileInputStream;
import java.io.InputStream;
import java.io.IOException;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Map;
import java.util.Properties;
import java.util.StringTokenizer;
import java.util.Enumeration;
import java.util.concurrent.ConcurrentHashMap;
import java.net.NetworkInterface;
import java.util.regex.Pattern;
import java.util.regex.Matcher;

import com.example.jtapi_develop.media.TutorialMicrophone;
import com.example.jtapi_develop.media.TutorialSpeaker;
import com.example.jtapi_develop.dmcc.AzureSpeechTranscriber;
import com.example.jtapi_develop.station.AvayaStation;
import com.example.jtapi_develop.station.ButtonTypes;
import ch.ecma.csta.binding.ButtonItem;
import ch.ecma.csta.binding.ButtonList;
import ch.ecma.csta.binding.ButtonPress;
import ch.ecma.csta.binding.ConnectionID;
import ch.ecma.csta.binding.DeviceID;
import ch.ecma.csta.binding.DisplayUpdatedEvent;
import ch.ecma.csta.binding.GetButtonInformation;
import ch.ecma.csta.binding.GetButtonInformationResponse;
import ch.ecma.csta.binding.HookswitchEvent;
import ch.ecma.csta.binding.LampModeEvent;
import ch.ecma.csta.binding.LocalDeviceID;
import ch.ecma.csta.binding.RingerStatusEvent;
import ch.ecma.csta.binding.SetHookswitchStatus;
import ch.ecma.csta.errors.CstaException;
import ch.ecma.csta.errors.InvalidDeviceStateException;
import ch.ecma.csta.monitor.MonitoringServices;
import ch.ecma.csta.physical.PhysicalDeviceAdapter;
import ch.ecma.csta.physical.PhysicalDeviceServices;
import ch.ecma.csta.callcontrol.CallControlListener;
import ch.ecma.csta.binding.DeliveredEvent;
import ch.ecma.csta.binding.EstablishedEvent;
import ch.ecma.csta.binding.BridgedEvent;
import ch.ecma.csta.binding.CallClearedEvent;
import ch.ecma.csta.binding.ConferencedEvent;
import ch.ecma.csta.binding.ConnectionClearedEvent;
import ch.ecma.csta.binding.DigitsDialedEvent;
import ch.ecma.csta.binding.DivertedEvent;
import ch.ecma.csta.binding.FailedEvent;
import ch.ecma.csta.binding.HeldEvent;
import ch.ecma.csta.binding.NetworkCapabilitiesChangedEvent;
import ch.ecma.csta.binding.NetworkReachedEvent;
import ch.ecma.csta.binding.OfferedEvent;
import ch.ecma.csta.binding.OriginatedEvent;
import ch.ecma.csta.binding.QueuedEvent;
import ch.ecma.csta.binding.RetrievedEvent;
import ch.ecma.csta.binding.ServiceInitiatedEvent;
import ch.ecma.csta.binding.TransferedEvent;
import com.avaya.csta.binding.EnteredDigitsEvent;
import com.avaya.csta.binding.ServiceObserveStateEvent;

import com.avaya.api.media.MediaFactory;
import com.avaya.api.media.MediaSession;
import com.avaya.api.media.audio.Audio;
import com.avaya.api.media.audio.MediaEncryption;
import com.avaya.api.media.channels.MediaSink;
import com.avaya.api.media.channels.MediaSource;
import com.avaya.api.sessionsvc.exceptions.SessionCleanedUpException;
import com.avaya.cmapi.APIProtocolVersion;
import com.avaya.cmapi.ServiceProvider;
import com.avaya.cmapi.ServiceProviderListener;
import com.avaya.cmapi.callinformation.CallInformationServices;
import com.avaya.cmapi.evt.ServerConnectionDownEvent;
import com.avaya.cmapi.evt.ServerSessionNotActiveEvent;
import com.avaya.cmapi.evt.ServerSessionTerminatedEvent;
import com.avaya.csta.async.AsynchronousCallback;
import com.avaya.csta.binding.GetCallInformation;
import com.avaya.csta.binding.GetCallInformationResponse;
import com.avaya.csta.binding.IPAddress;
import com.avaya.csta.binding.MediaInfo;
import com.avaya.csta.binding.MediaStartEvent;
import com.avaya.csta.binding.MediaStopEvent;
import com.avaya.csta.binding.RegisterFailedEvent;
import com.avaya.csta.binding.RegisterTerminalResponse;
import com.avaya.csta.binding.RegisteredEvent;
import com.avaya.csta.binding.ServiceLinkStatusEvent;
import com.avaya.csta.binding.TerminalUnregisteredEvent;
import com.avaya.csta.binding.UnregisterEvent;
import com.avaya.csta.binding.ValidateDeviceSecurityCode;
import com.avaya.csta.binding.ValidateDeviceSecurityCodeResponse;
import com.avaya.csta.binding.types.DependencyMode;
import com.avaya.csta.binding.types.DeviceInstance;
import com.avaya.csta.binding.types.MediaContent;
import com.avaya.csta.binding.types.MediaMode;
import com.avaya.csta.registration.RegistrationAdapter;
import com.avaya.csta.registration.RegistrationConstants;
import com.avaya.csta.registration.RegistrationServices;
import com.avaya.csta.terminal.TerminalListener;
import com.avaya.csta.terminal.MediaControlAdapter;
import com.avaya.mvcs.framework.CmapiKeys;
import com.avaya.mvcs.media.audio.Codec;

/**
 * This sample softphone application, registers with Communication Manager
 * via AEServer using the extension and other parameters defined in the properties
 * file. If a speaker and microphone devices are available the incomming media is
 * sent to the speaker device and sampled stream from the micorphone is sent to
 * the far end.
 * This application can be used for registering in telecommuter mode
 * by providing proper parameters in softphone.properties file.
 *
 * Registration is done Asysnchronously using Aysnchronous Services.
 *
 */

public class Softphone {
	@SuppressWarnings("unused")
	private int numClicks = 0;

	// *** 重要新增：用於給 Watchdog 呼叫 cleanup ***
	private static Softphone instance;

	private static final String PROP_FILE_CALL_SERVER = "callserver";
	private static final String PROP_FILE_LOCAL_RTP_ADDR = "localrtpaddr";
	private static final String PROP_FILE_LOCAL_RTP_PORT = "localrtpport";
	private static final String PROP_FILE_EXTENSION = "extension";
	private static final String PROP_FILE_EXT_PASSWORD = "password";
	private static final String PROP_FILE_OLD_REGISTRATION_TYPE = "old_registration_type";
	private static final String PROP_FILE_SHARED = "shared";
        private static final String PROP_FILE_FORCE_LOGIN = "forceLogin";
	private static final String PROP_FILE_CMAPI_SERVER = "cmapi1.server_ip";
	private static final String PROP_FILE_USERNAME = "cmapi1.username";
	private static final String PROP_FILE_PASSWORD = "cmapi1.password";
	private static final String PROP_FILE_SERVER_PORT = "cmapi1.server_port";
	private static final String PROP_FILE_SECURE = "cmapi1.secure";
        private static final String PROP_FILE_TELECOMM_EXTENSION = "telecommuterext";
        private static final String PROP_FILE_MEDIA_CODEC = "codec";
        private static final String PROP_FILE_MEDIA_ENCRYPTION = "encryption";
        private static final String PROP_FILE_E911="e911";
	private static final String PROP_FILE_DEPENDENCY_MODE = "dependency";
	private static final String PROP_FILE_MEDIA_MODE = "media";
	private static final String PROP_FILE_GET_CALL_INFO = "getCallInfo";
	private static final String PROP_DEVICE_INSTANCE = "deviceInstance";
	private static final String PROP_FILE_VALIDATE_PASSWORD = "validatePassword";
	private static final String PROP_FILE_UNICODE_SCRIPTS = "unicodeScripts";
	private static final String PROP_FILE_RTP_DIRECTION = "rtp.direction";
	private static final String PROP_FILE_MEDIA_CONTENT = "media.content";
	// *** UDP 端口範圍設定 ***
	private static final String PROP_FILE_UDP_PORT_MIN = "com.avaya.mvcs.media.MediaManagerServices.local_udpport_min";
	private static final String PROP_FILE_UDP_PORT_MAX = "com.avaya.mvcs.media.MediaManagerServices.local_udpport_max";

	private PhysicalDeviceServices deviceServices;
	private MonitoringServices montSvcs;
	private CallInformationServices callInfoSvcs;
	private ServiceProvider csta;
    private ServiceProviderListener serviceProviderListener;

	private boolean isRegistered = false;
	private boolean getCallInfo = false;

	private AvayaStation station;

	// The Device ID for our extension number will be supplied by the
	// Communication Manager API. The Connection ID is formulated from the
	// Device ID.

	private DeviceID device = null;
	private ConnectionID connection = null;
	private String switchAddr = "";
	private String localRTPClientAddr = "";
	private int localRTPClientPort = 47212;  // 保留作為備用，但優先使用端口範圍
	private String udpPortMin = "40000";     // *** UDP 端口範圍最小值 ***
	private String udpPortMax = "48000";     // *** UDP 端口範圍最大值 ***
	private String extension = "";
	private String password = "";
	private String teleCommuterExt = "";
        private String e911 = "";
	private String codec;
	private String encryption;
	private String unicodeScripts = "";
	private DependencyMode depMode = DependencyMode.MAIN;
	private MediaMode mediaMode = MediaMode.CLIENT;

	// *** Azure Speech Integration ***
	// Store mediaContent as member variable to determine customer/agent role
	private String mediaContent = "FULL";
	// Azure Speech Transcriber instance (created when call starts)
	private AzureSpeechTranscriber transcriber;

	// Current call UCID (kept for compatibility with existing code)
	private String currentUcid = null;

	// *** 簡化的 UCID 追蹤方案 ***
	// 說明：由於 DMCC CSTA 沒有標準的 javax.telephony.Call 物件，
	// 我們直接使用 ConnectionID 的字串表示作為 Key，
	// 並將 UCID (CallID) 作為 Value 進行追蹤
	//
	// Key: ConnectionID.toString() - 唯一識別一個連接
	// Value: UCID (CallID) - 用於錄音檔案命名
	private final Map<String, String> connectionUcidMap = new ConcurrentHashMap<>();

	// 保留 recordingUcid 用於 mediaStarted 到 mediaStopped 之間的快照
	private String recordingUcid = null;
        private boolean oldRegType = false;
	private boolean shared = false;
        private boolean forceLogin = false;
        private boolean isMultiple = false;
        private DeviceInstance deviceInstance = DeviceInstance.VALUE_0;

	public static final int BUTTON_DROP = 0x102;
	public static final int BUTTON_CONFERENCE = 0x103;
	public static final int BUTTON_TRANSFER = 0x104;
	public static final int BUTTON_HOLD = 0x105;

	private MyRegistrationListener registrationListener;
	private MyPhysicalDeviceListener physicalDeviceListener;
	private MyMediaControlListener mediaControlListener;
	private MyCallControlListener callControlListener;

	// The MediaSession and the Audio associated with it
	private MediaSession mediaSession;
	private Audio audio;

	// Microphone and Speaker
	private MediaSource microphone;
	private MediaSink speaker;

	// Assuming there are 40 buttons on button module 1.
	private int CurrentGreenLampsState[] = new int[41];
	private int CurrentRedLampsState[] = new int[41];

    private RegistrationServices regSvcs;
    private int negotiatedVersionId = APIProtocolVersion.VERSION_CURRENT_ID;

    // Used to reconnect to the AE Server
    private Properties reconnectProps;
    private MediaInfo localMediaInfo;

    private String tcpReceiveBufferSize = null;

    MediaFactory mediaFactory = null;

	// The latest MediaStartEvent that was registered by the station's
	// MediaControlListener
	// private MediaStartEvent lastMediaStartEvent = null;

    public Softphone(String propertiesFile) throws Exception {

    	String cmapiServerIp;
    	String cmapiUsername;
    	String cmapiPassword;
    	String cmapiServerPort;
    	String cmapiSecure;
    	String cmapiTrustStoreLocation;

    	//  add following properties for validation client and service side certifications
    	String cmapiTrustStorePassword;
    	String cmapiKeyStoreLocation;
    	String cmapiKeyStorePassword;
    	String cmapiKeyStoreType;
    	String isValidPeer;
    	String validatePassword;
        String hostnameValidation;

    	Properties appProp = new Properties();
    	try (InputStream input = new FileInputStream(propertiesFile)) {
    		appProp.load(input);
    		System.out.println("Loaded properties from: " + propertiesFile);
    	} catch (IOException ex) {
    		System.out.println("Could not load properties file: " + propertiesFile);
    		ex.printStackTrace();
    		throw ex;
    	}

    	switchAddr = appProp.getProperty(PROP_FILE_CALL_SERVER);
    	localRTPClientAddr = appProp.getProperty(PROP_FILE_LOCAL_RTP_ADDR, "local");
    	try {
    		localRTPClientPort = Integer.parseInt(appProp.getProperty(PROP_FILE_LOCAL_RTP_PORT));
    	} catch (NumberFormatException e) {
    		localRTPClientPort = 47212;
    	}
    	extension = appProp.getProperty(PROP_FILE_EXTENSION);
    	password = appProp.getProperty(PROP_FILE_EXT_PASSWORD);
        String oldregtype = appProp.getProperty(PROP_FILE_OLD_REGISTRATION_TYPE);
    	String sharedStr = appProp.getProperty(PROP_FILE_SHARED);
    	String forcelogin = appProp.getProperty(PROP_FILE_FORCE_LOGIN);
    	String dependency = appProp.getProperty(PROP_FILE_DEPENDENCY_MODE);
    	String media = appProp.getProperty(PROP_FILE_MEDIA_MODE);
    	cmapiServerIp = appProp.getProperty(PROP_FILE_CMAPI_SERVER);
    	cmapiUsername = appProp.getProperty(PROP_FILE_USERNAME);
    	cmapiPassword = appProp.getProperty(PROP_FILE_PASSWORD);
    	teleCommuterExt = appProp.getProperty(PROP_FILE_TELECOMM_EXTENSION);
    	codec = appProp.getProperty(PROP_FILE_MEDIA_CODEC, "g711U");
    	encryption = appProp.getProperty(PROP_FILE_MEDIA_ENCRYPTION, "none");
    	validatePassword = appProp.getProperty(PROP_FILE_VALIDATE_PASSWORD, "false");
    	unicodeScripts = appProp.getProperty(PROP_FILE_UNICODE_SCRIPTS, "");
    	hostnameValidation = appProp.getProperty(CmapiKeys.VALIDATE_SERVER_CERTIFICATE_HOSTNAME);
    	String devInstance = appProp.getProperty(PROP_DEVICE_INSTANCE);
    	String direction = appProp.getProperty(PROP_FILE_RTP_DIRECTION, "XMIT_RCV");
    	// *** Changed: Store mediaContent as member variable instead of local variable ***
    	this.mediaContent = appProp.getProperty(PROP_FILE_MEDIA_CONTENT, "FULL");

    	// *** 讀取 UDP 端口範圍設定 ***
    	this.udpPortMin = appProp.getProperty(PROP_FILE_UDP_PORT_MIN, "40000");
    	this.udpPortMax = appProp.getProperty(PROP_FILE_UDP_PORT_MAX, "48000");
    	System.out.println("[UDP CONFIG] Port range: " + udpPortMin + " - " + udpPortMax);

    	// If there is no entry then we will assume the connection is secure.
    	cmapiServerPort = appProp.getProperty(PROP_FILE_SERVER_PORT, "4722");
    	cmapiSecure = appProp.getProperty(PROP_FILE_SECURE, "true");
    	cmapiTrustStoreLocation = appProp.getProperty(CmapiKeys.TRUST_STORE_LOCATION);

    	// add following properties for validation client and service side certifications
    	cmapiTrustStorePassword = appProp.getProperty(CmapiKeys.TRUST_STORE_PASSWORD);
    	cmapiKeyStoreLocation = appProp.getProperty(CmapiKeys.KEY_STORE_LOCATION);
    	cmapiKeyStorePassword = appProp.getProperty(CmapiKeys.KEY_STORE_PASSWORD);
    	cmapiKeyStoreType = appProp.getProperty(CmapiKeys.KEY_STORE_TYPE);
    	isValidPeer = appProp.getProperty(CmapiKeys.VALIDATE_SERVER_CERTIFICATE);

    	Properties spProp = new Properties();
        // *** 優化：減少超時時間，避免註銷時卡住太久 ***
        spProp.setProperty(CmapiKeys.SESSION_DURATION_TIMER, "30");  // 從 240 秒降到 30 秒
        spProp.setProperty(CmapiKeys.SESSION_CLEANUP_TIMER, "1");   // 從 120 秒降到 10 秒
    	spProp.setProperty(CmapiKeys.SERVICE_PROVIDER_ADDRESS, cmapiServerIp);
    	spProp.setProperty(CmapiKeys.CMAPI_USERNAME, cmapiUsername);
    	spProp.setProperty(CmapiKeys.CMAPI_PASSWORD, cmapiPassword);
    	spProp.setProperty(CmapiKeys.SERVICE_PROVIDER_PORT, cmapiServerPort);
    	spProp.setProperty(CmapiKeys.SECURE_SERVICE_PROVIDER, cmapiSecure);

    //	spProp.setProperty(CmapiKeys.SESSION_PROTOCOL_VERSION,
    //		APIProtocolVersion.VERSION_4_2);

        // set the list of protocol versions we support.
    	spProp.put(CmapiKeys.SESSION_PROTOCOL_VERSION_LIST, APIProtocolVersion.VERSION_LIST);

    	if (cmapiTrustStoreLocation != null) {
    		spProp.setProperty(CmapiKeys.TRUST_STORE_LOCATION,
    				cmapiTrustStoreLocation.trim());
    	}

    	// add following properties for validation client and service side certifications
    	if(cmapiTrustStorePassword != null){
    		spProp.setProperty(CmapiKeys.TRUST_STORE_PASSWORD, cmapiTrustStorePassword.trim());
    	}
    	if(cmapiKeyStoreLocation != null){
    		spProp.setProperty(CmapiKeys.KEY_STORE_LOCATION, cmapiKeyStoreLocation.trim());
    	}
    	if(cmapiKeyStorePassword != null){
    		spProp.setProperty(CmapiKeys.KEY_STORE_PASSWORD, cmapiKeyStorePassword.trim());
    	}
    	if(cmapiKeyStoreType != null){
    		spProp.setProperty(CmapiKeys.KEY_STORE_TYPE, cmapiKeyStoreType.trim());
    	}
    	if(isValidPeer != null){
    		spProp.setProperty(CmapiKeys.VALIDATE_SERVER_CERTIFICATE, isValidPeer.trim());
    	}
        if(hostnameValidation != null){
            spProp.setProperty(CmapiKeys.VALIDATE_SERVER_CERTIFICATE_HOSTNAME, hostnameValidation.trim());
        }

    	if ("true".equals(oldregtype))
    	{
    		oldRegType = true;
    	}
    	if ("true".equals(forcelogin))
    	{
    		forceLogin = true;
    	}
    	if ("true".equals(sharedStr))
    	{
	    	shared = true;
	    }
    	if ("true".equals(appProp.getProperty(PROP_FILE_GET_CALL_INFO)))
    	{
    		getCallInfo = true;
    	}
    	if (dependency == null)
    	{
    		depMode = DependencyMode.MAIN;
    	}
    	else if (dependency.equalsIgnoreCase("MAIN"))
    		depMode = DependencyMode.MAIN;
    	else if (dependency.equalsIgnoreCase("INDEPENDENT"))
    		depMode = DependencyMode.INDEPENDENT;
    	else
    		// default dependency mode is DEPENDENT
    		depMode = DependencyMode.DEPENDENT;

    	if (media == null)
    		mediaMode = MediaMode.CLIENT;
    	else if (media.equalsIgnoreCase("CLIENT"))
    		mediaMode = MediaMode.CLIENT;
    	else if (media.equalsIgnoreCase("SERVER"))
    		mediaMode = MediaMode.SERVER;
    	else if (media.equalsIgnoreCase("NONE"))
    		mediaMode = MediaMode.NONE;
    	else if (media.equalsIgnoreCase("TELECOMMUTER")) {
    		mediaMode = MediaMode.TELECOMMUTER;
    		teleCommuterExt = appProp.getProperty(PROP_FILE_TELECOMM_EXTENSION).trim();
    		e911 = appProp.getProperty(PROP_FILE_E911);
    		if(e911 != null)
    		{
    			e911 = e911.trim();
    		}

    	} else
    		// default media mode is client media
    		mediaMode = MediaMode.CLIENT;

    	// for backward compatibility sake.
    	if(dependency == null && media == null )
    	{
    		if (shared)
    		{
    			depMode = DependencyMode.DEPENDENT;
    			mediaMode = MediaMode.NONE;
    		}
    		else if (teleCommuterExt != null)
    		{

    			depMode = DependencyMode.MAIN;
    			mediaMode = MediaMode.TELECOMMUTER;
    			teleCommuterExt = appProp.getProperty(PROP_FILE_TELECOMM_EXTENSION).trim();
    			e911 = appProp.getProperty(PROP_FILE_E911);
    			if(e911 != null)
    			{
    				e911 = e911.trim();
    			}
    		}
    	}

        String sessionMode = appProp.getProperty("sessionMode");
    	if(sessionMode != null && sessionMode.trim().equalsIgnoreCase("MULTIPLE")) {
    		isMultiple = true;
    	}

    	if (!"".equals(devInstance)){
    		if("1".equals(devInstance)){
    			deviceInstance = DeviceInstance.VALUE_1;
    		}
    		else if("2".equals(devInstance)){
    			deviceInstance = DeviceInstance.VALUE_2;
    		}
    		else if("3".equals(devInstance)){
    			deviceInstance = DeviceInstance.VALUE_3;
    		}
    		else if("4".equals(devInstance)){
    			deviceInstance = DeviceInstance.VALUE_4;
    		}
    		else if("5".equals(devInstance)){
    			deviceInstance = DeviceInstance.VALUE_5;
    		}
    		else if("6".equals(devInstance)){
    			deviceInstance = DeviceInstance.VALUE_6;
    		}
    		else if("7".equals(devInstance)){
    			deviceInstance = DeviceInstance.VALUE_7;
    		}
    		else if("8".equals(devInstance)){
    			deviceInstance = DeviceInstance.VALUE_8;
    		}
    		else if("9".equals(devInstance)){
    			deviceInstance = DeviceInstance.VALUE_9;
    		}
    	}

    	// Set the TCP Receive Buffer Size in the property file
    	tcpReceiveBufferSize = appProp.getProperty(CmapiKeys.TCP_RECEIVE_BUFFER_SIZE);
        if (tcpReceiveBufferSize != null){
            spProp.setProperty(CmapiKeys.TCP_RECEIVE_BUFFER_SIZE, tcpReceiveBufferSize);
        }

    	// Get a handle to the ServiceProvider class.
    	csta = ServiceProvider.getServiceProvider(spProp);
        reconnectProps = spProp;

    	String protocol = csta.getNegotiatedAPIVersion();
    	System.out.println("Negotiated protocol version = "+protocol+" : "+APIProtocolVersion.getAPIRelease(protocol));

    	negotiatedVersionId = APIProtocolVersion.getAPIVersionId(protocol);

    	// Create new AvayaStation object.
    	station = new AvayaStation();
    	station.init(switchAddr, "", extension, deviceInstance, csta, isMultiple);

    	device = station.getDeviceID();

    	regSvcs = (RegistrationServices) csta.getService(
    			com.avaya.csta.registration.RegistrationServices.class.getName());

    	System.out.println(device.getContent());

    	// A connection ID is needed for requests to data services (tone
    	// detection) and voice unit services (playing and recording files).
    	// It is formulated from the device ID.
    	connection = new ConnectionID();
    	LocalDeviceID lid = new LocalDeviceID();
    	lid.setStaticID(device);
    	connection.setDeviceID(lid);

    	// get the physical device services
    	// deviceServices = csta.getPhysicalDeviceServices();
    	deviceServices = (PhysicalDeviceServices) csta
    	.getService(ch.ecma.csta.physical.PhysicalDeviceServices.class
    			.getName());

    	montSvcs = (MonitoringServices) csta
    	.getService(ch.ecma.csta.monitor.MonitoringServices.class
    			.getName());

    	if( getCallInfo )
    	{
    			callInfoSvcs = (CallInformationServices)csta.getService(
    					CallInformationServices.class.getName());
    	}
    	// Add physical device and registration listeners.
    	addListeners();

    	if( "true".equals(validatePassword))
    	{
    		if( negotiatedVersionId >= APIProtocolVersion.getAPIVersionId(APIProtocolVersion.VERSION_4_2)){

    			ValidateDeviceSecurityCode req = new ValidateDeviceSecurityCode();
    			ValidateDeviceSecurityCodeResponse resp = null;
    			req.setDevice(device);
    			req.setSecurityCode(password);

    			try{
    				resp = regSvcs.validateDeviceSecurityCode(req);
    			}catch (Exception e){
    				System.out.println("validateDeviceSecurityCode request failed resp=" + e.getMessage());
    			}

    			if(resp != null && resp.getResponse() != 0){
    				String [] errStr = resp.getReason().split("-");
    				System.out.println("Invalid password in properties file for device=" + device );
    				for(int i=0; i < errStr.length; i++){
    					System.out.println(errStr[i]);
    				}
    			}
    		}
    	}

    	MediaInfo localMediaInfo = new MediaInfo();
    	if (mediaMode == MediaMode.CLIENT) {
    		// *** 設定 UDP 端口範圍屬性給 MediaFactory ***
    		Properties mediaProps = new Properties();
    		mediaProps.setProperty(PROP_FILE_UDP_PORT_MIN, udpPortMin);
    		mediaProps.setProperty(PROP_FILE_UDP_PORT_MAX, udpPortMax);
    		System.out.println("[MEDIA FACTORY] Creating with UDP port range: " + udpPortMin + "-" + udpPortMax);

    		mediaFactory = MediaFactory.createFactory(mediaProps);

    		// Determine RtpDirection based on property setting
    		com.avaya.api.media.audio.RtpDirection rtpDirection = com.avaya.api.media.audio.RtpDirection.XMIT_RCV; // default
    		if ("RCV_ONLY".equalsIgnoreCase(direction)) {
    			rtpDirection = com.avaya.api.media.audio.RtpDirection.RCV_ONLY;
    			System.out.println("RTP Direction set to: RCV_ONLY (Receive Only)");
    		} else if ("XMIT_ONLY".equalsIgnoreCase(direction)) {
    			rtpDirection = com.avaya.api.media.audio.RtpDirection.XMIT_ONLY;
    			System.out.println("RTP Direction set to: XMIT_ONLY (Transmit Only)");
    		} else {
    			System.out.println("RTP Direction set to: XMIT_RCV (Bidirectional)");
    		}

    		// *** 修改：優先使用自動端口選擇（從配置的範圍），讓 MediaFactory 管理端口 ***
    		// 根據 Avaya CMAPI SDK 最佳實踐：
    		// - 使用 createAudio(extension, rtpDirection) 時，MediaFactory 會自動從配置的端口範圍選擇
    		// - 只有在明確需要指定端口時才使用 createAudio(extension, addr, addr, rtpDirection)
    		//
    		// Create Audio and MediaSession from the Factory
    		if (localRTPClientAddr.equals("local") || localRTPClientAddr.equals("preferipv6")) {
    			// 完全自動：IP 和端口都由 MediaFactory 自動選擇（從配置的端口範圍）
    			if (localRTPClientAddr.equals("preferipv6")) {
    				System.out.println("[RTP DEBUG] IPv6 preference noted, but using automatic selection for best compatibility");
    			}
    			audio = mediaFactory.createAudio(extension, rtpDirection);
    			mediaSession = mediaFactory.createMediaSession(extension, audio);
    			System.out.println("[RTP DEBUG] Created Audio with automatic selection (UDP range: " + udpPortMin + "-" + udpPortMax + ")");
    		} else {
    			// 舊版本相容：如果明確指定了 IP 和端口，則使用指定的值
    			// 注意：這種方式會繞過 MediaFactory 的端口範圍管理
        		InetSocketAddress userRtpAddr = new InetSocketAddress(localRTPClientAddr, localRTPClientPort);
        		InetSocketAddress userRtcpAddr = new InetSocketAddress(localRTPClientAddr, localRTPClientPort+1);
    			audio = mediaFactory.createAudio(extension, userRtpAddr, userRtcpAddr, rtpDirection);
    			mediaSession = mediaFactory.createMediaSession(extension, audio);
    			System.out.println("[RTP DEBUG] Created Audio with FIXED IP:Port (" + localRTPClientAddr + ":" + localRTPClientPort + ")");
    			System.out.println("[RTP WARNING] Using fixed port bypasses UDP port range configuration!");
    		}

    		// Create a Source and attach it to the MediaSession
    		// microphone = (MediaSource) new TutorialMicrophone();
    		// mediaSession.attachSource(microphone);

    		// Create a Sink and attach it to the MediaSession
    		TutorialSpeaker tutorialSpeaker = new TutorialSpeaker();
    		tutorialSpeaker.setMediaContent(mediaContent);
    		tutorialSpeaker.setExtension(extension); // Set extension for remix feature
    		speaker = (MediaSink) tutorialSpeaker;
    		mediaSession.attachSink(speaker);

    		// Create Local RTP Address. The local RTP/RTCP Address
    		// can be retrieved from Audio (RTP Stack).
    		IPAddress localRtpAddress = new IPAddress();
    		localRtpAddress.setAddress(audio.getLocalRTPAddress().getAddress()
    				.getHostAddress());
    		localRtpAddress.setPort(new Integer(audio.getLocalRTPAddress()
    				.getPort()));
    		localMediaInfo.setRtpAddress(localRtpAddress);

    		// Create Local RTCP Address
    		IPAddress localRtcpAddress = new IPAddress();
    		localRtcpAddress.setAddress(audio.getLocalRTCPAddress()
    				.getAddress().getHostAddress());
    		localRtcpAddress.setPort(new Integer(audio.getLocalRTCPAddress()
    				.getPort()));
    		localMediaInfo.setRtcpAddress(localRtcpAddress);

    		// *** DEBUG: 顯示實際綁定的 RTP/RTCP 地址和端口 ***
    		System.out.println("========================================");
    		System.out.println("[RTP BINDING] Extension: " + extension);
    		System.out.println("[RTP BINDING] Local RTP:  " + localRtpAddress.getAddress() + ":" + localRtpAddress.getPort());
    		System.out.println("[RTP BINDING] Local RTCP: " + localRtcpAddress.getAddress() + ":" + localRtcpAddress.getPort());
    		System.out.println("========================================");
    	}

		// Create Local Codec and set default as G.711U
		String[] codecList = null;
		int packetSize = Codec.DEFAULT_PACKET_SIZE;

		if (Audio.G711U.equalsIgnoreCase(codec))
			codecList = new String[]  { Audio.G711U };
		else if (Audio.G711A.equalsIgnoreCase(codec))
			codecList = new String[] { Audio.G711A };
		else if (Audio.G729.equalsIgnoreCase(codec))
			codecList = new String[] { Audio.G729 };
		else if (Audio.G729A.equalsIgnoreCase(codec))
			codecList = new String[] { Audio.G729A };
		else if (Audio.G723.equalsIgnoreCase(codec)) { // N.B. g723 is only valid
			// for client media mode
			codecList = new String[] { Audio.G723 };
			packetSize = Codec.G723_PACKET_SIZE;
		} else {
			// default
			codec = Audio.G711U;
			codecList = new String[] { Audio.G711U };
		}
		localMediaInfo.setCodecs(codecList);

		if (microphone != null)
		    microphone.setCodec(codec, packetSize); // N.B. check that microphone & speaker
		if (speaker != null)
		    speaker.setCodec(codec, packetSize);    // support the codec that you intend to use.
		// Currently, TutorialMicrophone & TutorialSpeaker
		// only support G.711U & G.711A codecs.

        // check and set the optional media encryption settings
        if (Audio.SRTP_AES128_HMAC32_ENC_AUTH.equalsIgnoreCase(encryption) ||
        	Audio.SRTP_AES128_HMAC80_ENC_AUTH.equalsIgnoreCase(encryption) ||
        	Audio.SRTP_AES128_HMAC32_UNENC_AUTH.equalsIgnoreCase(encryption) ||
        	Audio.SRTP_AES128_HMAC80_UNENC_AUTH.equalsIgnoreCase(encryption)) {
        	System.out.println("This application does not support media encryption type="+encryption);
            removeListeners();
            station.cleanup();
            csta.disconnect(true);
            System.exit(1);
        } else if (Audio.SRTP_AES128_HMAC32_ENC_UNAUTH.equalsIgnoreCase(encryption))
            localMediaInfo.setEncryptionList(new String[] { Audio.SRTP_AES128_HMAC32_ENC_UNAUTH });
        else if (Audio.SRTP_AES128_HMAC80_ENC_UNAUTH.equalsIgnoreCase(encryption))
            localMediaInfo.setEncryptionList(new String[] { Audio.SRTP_AES128_HMAC80_ENC_UNAUTH });
        else if (Audio.SRTP_AES128_HMAC32_UNENC_UNAUTH.equalsIgnoreCase(encryption))
            localMediaInfo.setEncryptionList(new String[] { Audio.SRTP_AES128_HMAC32_UNENC_UNAUTH });
        else if (Audio.SRTP_AES128_HMAC80_UNENC_UNAUTH.equalsIgnoreCase(encryption))
            localMediaInfo.setEncryptionList(new String[] { Audio.SRTP_AES128_HMAC80_UNENC_UNAUTH });
        else if (Audio.AES.equalsIgnoreCase(encryption))
            localMediaInfo.setEncryptionList(new String[] { Audio.AES });
        else if (Audio.NOENCRYPTION.equalsIgnoreCase(encryption))
            localMediaInfo.setEncryptionList(new String[] { Audio.NOENCRYPTION });
        else // default
            localMediaInfo.setEncryptionList(new String[] {Audio.AES, Audio.NOENCRYPTION});

		System.out.println("setupAudio"
				+ ": codec=" + localMediaInfo.getCodecs()[0]
			    + ", encryption=" + localMediaInfo.getEncryptionList()[0]);

		// Convert mediaContent string to MediaContent enum
		MediaContent mediaContentEnum = null;
		if ("MAIN_STATION_ONLY".equalsIgnoreCase(mediaContent)) {
			mediaContentEnum = MediaContent.MAIN_STATION_ONLY;
			System.out.println("MediaContent set to: MAIN_STATION_ONLY (Receive only remote audio)");
		} else if ("ALL_BUT_MAIN_STATION".equalsIgnoreCase(mediaContent)) {
			mediaContentEnum = MediaContent.ALL_BUT_MAIN_STATION;
			System.out.println("MediaContent set to: ALL_BUT_MAIN_STATION");
		} else if ("FULL".equalsIgnoreCase(mediaContent)) {
			mediaContentEnum = MediaContent.FULL;
			System.out.println("MediaContent set to: FULL (Bidirectional audio)");
		} else {
			// Default to FULL if not specified or invalid
			System.out.println("MediaContent not specified or invalid, using default (FULL)");
		}

    	try {
    	    if (oldRegType) {
    		// add the TerminalListener before registering
    		station.addListener(new MyTerminalListener());

    		// Use deprecated registerDevice
    		station.register(password, shared, null);
    	    } else {
        		// Use asynchronous registerTerminal since we don't need to block this
        		// thread waiting for the response.
        		station.register(password, depMode, mediaMode, teleCommuterExt, e911, forceLogin,
        				localMediaInfo, unicodeScripts, mediaContentEnum, new MyAsyncRegistrationCallback());
    	    }
    	}
    	catch (Exception e){
    		System.out.println(e.getMessage());
			System.out.println("Terminating application");
    		cleanup();
    		System.exit(0);
    	}
    }

    public String findLocalIPAddress(boolean preferIPv6) {
        String cleanIPAddr = "";
        String token = "%\\d";
        String eth, localIPv6 = null, localIPv4 = null;

	try {
	Enumeration<NetworkInterface> networkInterfaces = NetworkInterface.getNetworkInterfaces();

	while(networkInterfaces.hasMoreElements()) {
		NetworkInterface ni = (NetworkInterface) networkInterfaces.nextElement();
		eth = ni.getName();

		Enumeration<InetAddress> networkAddresses = ni.getInetAddresses();

		while (networkAddresses.hasMoreElements()){
			InetAddress ip = (InetAddress) networkAddresses.nextElement();

			// Filter out link-local and loop back addresses as they are not valid
			if(!eth.equals("lo") && !ip.isLinkLocalAddress()) {
				Pattern pattern = Pattern.compile(token);
				Matcher matcher = pattern.matcher(ip.getHostAddress());
				cleanIPAddr = matcher.replaceAll("");

				if (cleanIPAddr.replaceAll("[^:]","").length() > 1)
					localIPv6 = cleanIPAddr;
				if (cleanIPAddr.replaceAll("[^.]","").length() > 1)
					localIPv4 = cleanIPAddr;
			}
		}
	}
	} catch (Exception e) {
		e.printStackTrace();
	}
	if (preferIPv6 && localIPv6 != null ) {
		return localIPv6;
	} else {
		return localIPv4;
	}
    }

	public static void main(String[] args) throws Exception {

		String propertiesFile = "softphone.properties";
		final String heartbeatId; // 必須宣告為 final 才能在 Shutdown Hook 中使用

		if (args.length >= 1) {
			if (args[0].equals("-h") || args[0].equals("-?")) {
				System.out.println("Usage: Softphone [propertiesfile] [heartbeatId]\n");
				System.out.println("       Example: Softphone softphone_customer.properties 1420-customer-123456");
				System.out.println("       (defaults to " + propertiesFile + ")");
				return;
			} else {
				propertiesFile = args[0];
			}
		}

		if (args.length >= 2) {
			heartbeatId = args[1];
			System.out.println("Starting Softphone with Heartbeat ID: " + heartbeatId);
		} else {
			heartbeatId = null; // 必須明確初始化
		}

		instance = new Softphone(propertiesFile);
		System.out.println("Softphone initialized successfully. Waiting for events...");

		// *** 核心修改：註冊 Shutdown Hook 確保進程終止時執行清理 ***
		// 這個 Hook 會在以下情況被觸發：
		// 1. 主程式呼叫 process.destroy()
		// 2. Watchdog 超時呼叫 System.exit()
		// 3. 使用者按下 Ctrl+C
		Runtime.getRuntime().addShutdownHook(new Thread(() -> {
			System.out.println("[Shutdown Hook] JVM is shutting down. Performing cleanup for " + heartbeatId);
			if (instance != null) {
				// 呼叫關鍵的 cleanup 方法來註銷設備
				instance.cleanup();
				System.out.println("[Shutdown Hook] Cleanup completed.");
			}
		}));

		// 如果提供了 heartbeatId，啟動心跳監測
		if (heartbeatId != null) {
			startWatchdog(heartbeatId);
		}

	}

	/**
	 * !!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!
	 * ! 重要新增：啟動心跳監測 Watchdog 執行緒                      !
	 * !!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!
	 */
	private static void startWatchdog(String heartbeatId) {
		Thread watchdogThread = new Thread(() -> {
			// 心跳檔案和關閉信號檔案的路徑
			java.nio.file.Path heartbeatPath = java.nio.file.Paths.get(System.getProperty("java.io.tmpdir"), "dmcc_heartbeat", heartbeatId + ".hb");
			java.nio.file.Path shutdownPath = java.nio.file.Paths.get(System.getProperty("java.io.tmpdir"), "dmcc_heartbeat", heartbeatId + ".shutdown");
			final long TIMEOUT_MS = 60000; // 60 秒超時

			System.out.println("[Watchdog-" + heartbeatId + "] Started. Monitoring heartbeat: " + heartbeatPath);
			System.out.println("[Watchdog-" + heartbeatId + "] Monitoring shutdown signal: " + shutdownPath);

			int checkCount = 0;
			while (!Thread.currentThread().isInterrupted()) {
				try {
					checkCount++;

					// *** 優先檢查：是否收到優雅關閉信號 ***
					boolean shutdownExists = java.nio.file.Files.exists(shutdownPath);

					// 每 10 次檢查輸出一次狀態（避免日誌過多）
					if (checkCount % 10 == 0) {
						System.out.println("[Watchdog-" + heartbeatId + "] 🔍 檢查 #" + checkCount + " - 關閉信號: " + shutdownExists);
					}

					if (shutdownExists) {
						System.out.println("[Watchdog-" + heartbeatId + "] 🛑 收到優雅關閉信號，開始執行清理...");
						if (instance != null) {
							instance.cleanup(); // 執行完整的 DMCC 註銷
						}
						System.out.println("[Watchdog-" + heartbeatId + "] ✅ 清理完成，正常退出");
						System.exit(0);
					}

					// 每 2 秒檢查一次（加快響應速度）
					Thread.sleep(2000);

					if (java.nio.file.Files.exists(heartbeatPath)) {
						long lastModified = java.nio.file.Files.getLastModifiedTime(heartbeatPath).toMillis();
						long now = System.currentTimeMillis();

						if (now - lastModified > TIMEOUT_MS) {
							System.err.println("[Watchdog-" + heartbeatId + "] ⚠️ 心跳超時！最後更新: " + (now - lastModified) + "ms 前");
							System.err.println("[Watchdog-" + heartbeatId + "] 主進程可能已崩潰，執行緊急清理...");
							if (instance != null) {
								instance.cleanup(); // 執行清理
							}
							System.exit(0); // 終止自身程序
						}
					} else {
						// 如果檔案一開始就找不到，也等 60 秒後自殺
						System.err.println("[Watchdog-" + heartbeatId + "] ⚠️ 心跳檔案不存在，等待超時...");
						Thread.sleep(45000); // 再等 45 秒湊滿 60 秒超時
						if (!java.nio.file.Files.exists(heartbeatPath)) {
							System.err.println("[Watchdog-" + heartbeatId + "] ⚠️ 心跳檔案持續不存在，執行緊急清理...");
							if (instance != null) {
								instance.cleanup();
							}
							System.exit(0);
						}
					}
				} catch (InterruptedException e) {
					System.out.println("[Watchdog-" + heartbeatId + "] Interrupted. Shutting down.");
					Thread.currentThread().interrupt();
					break;
				} catch (Exception e) {
					System.err.println("[Watchdog-" + heartbeatId + "] Error during check: " + e.getMessage());
				}
			}
		});

		watchdogThread.setDaemon(true); // 設定為守護執行緒
		watchdogThread.setName("Watchdog-" + heartbeatId);
		watchdogThread.start();
	}

	/**
	 * Creates listener objects for the different services and adds them so the
	 * app will be informed of events coming from the various services.
	 */
	private void addListeners() throws CstaException, Exception {
		// Add an AvayaStationListner to receive events indicating phone rings,
		// lamp and display updates.
		physicalDeviceListener = new MyPhysicalDeviceListener();
		montSvcs.addPhysicalDeviceListener(device, physicalDeviceListener);

		// Add a listener so we can receive events indicating when the phone is
		// registered or unregistered.
		registrationListener = new MyRegistrationListener();
		montSvcs.addRegistrationListener(device, registrationListener);

		// Add CallControlListener to receive call events and capture UCID
		callControlListener = new MyCallControlListener();
		montSvcs.addCallControlListener(device, callControlListener);
		System.out.println("*** CallControlListener added for device: " + device.getContent() + " ***");

		if (mediaMode == MediaMode.CLIENT) {
			// Add a listener to receive Media Events
			mediaControlListener = new MyMediaControlListener();
			montSvcs.addMediaControlListener(device, mediaControlListener);
			System.out.println("*** MediaControlListener added for device: " + device.getContent() + " ***");
		} else {
			System.out.println("*** MediaMode is not CLIENT, current mode: " + mediaMode + " ***");
		}

        // Add a service provider listener to receive events indicating
        // the state of the server connection or session.
        serviceProviderListener = new MyServiceProviderListener();
        csta.addServiceProviderListener(serviceProviderListener);
	}

	/**
	 * Removes all of the listeners that were added for the various services.
	 */
	private void removeListeners() throws CstaException {
		montSvcs.removePhysicalDeviceListener(device, physicalDeviceListener);
		montSvcs.removeRegistrationListener(device, registrationListener);
		montSvcs.removeCallControlListener(device, callControlListener);
		if (mediaMode == MediaMode.CLIENT) {
			montSvcs.removeMediaControlListener(device, mediaControlListener);
		}
	}

	/**
	 * This method assures us that we unregister our extension, remove all the
	 * listeners, stop collecting DTMF tones and stop any announcements or
	 * recordings that were happening. The connector server will cleanup if a
	 * client goes away without doing this cleanup, but it's best to be safe.
	 */
	public void cleanup() {
		System.out.println("The application is terminating: clean up.");
		System.out.println("[Cleanup] Extension: " + extension + ", Device: " + (station.getDeviceID() != null ? station.getDeviceID().getContent() : "null"));

		// There is a chance that AvayaStation has already cleaned up as a
		// result of getting the unregistered event. In this case, the station
		// is already unregistered, the device ID has been released, and the
		// server should have cleaned up. Don't bother doing anything else.
		if (station.getDeviceID() == null) {
			System.out.println("[Cleanup] Device ID is null, skipping cleanup.");
			return;
		}

		try {
			// Cleanup Local audio
			System.out.println("[Cleanup] Cleaning up audio...");
			if (audio != null) {
				audio.cleanup();
			}

			// Make sure no listeners were left around.
			System.out.println("[Cleanup] Removing listeners...");
			removeListeners();

			// Call the synchronous version of unregister() because we want the
			// unregister to succeed before cleaning up and disconnecting.
            if(isMultiple) {
                try {
                    System.out.println("[Cleanup] Multiple mode: calling station.cleanup()...");
                    station.cleanup();
                } catch(InvalidDeviceStateException idse) {
                	if(isRegistered){
                		System.out.println("[Cleanup] Device state exception, calling station.unregister()...");
                		station.unregister();
                	}
                    station.cleanup();
                }
            }
            else {
            	if(isRegistered){
            		System.out.println("[Cleanup] *** Calling station.unregister() for device: " + station.getDeviceID().getContent() + " ***");
            		station.unregister();
            		System.out.println("[Cleanup] ✅ station.unregister() completed");
            	} else {
            		System.out.println("[Cleanup] ⚠️ Device not registered, skipping unregister");
            	}
                System.out.println("[Cleanup] Calling station.cleanup()...");
                station.cleanup();
            }
			// provider.disconnect will disconnect from the server and
			// terminate the active session.
			csta.disconnect(true);
			// release all resources associated with service provider
			// e.g, worker threads, timer threads etc...
			csta.stopServiceProvider();
			// release the NIO-ChannelServicer thread associated
			// with media factory by calling the shutdown.
			if( mediaFactory != null){
			    mediaFactory.shutdown();
			}
		} catch (Exception e) {
			System.out.println("Could not clean up properly");
			e.printStackTrace(System.out);
		}
	}

	private class MyTerminalListener implements TerminalListener {
		public void registered(RegisteredEvent event) {
			System.out.println("Softphone registered");
			isRegistered = true;

			GetButtonInformation request = new GetButtonInformation();
			request.setDevice(device);
			try {
				GetButtonInformationResponse resp = deviceServices.getButtonInformation(request);
				ButtonList list = resp.getButtonList();
				ButtonList termList = new ButtonList();
				System.out.println("Button Count: " + list.getButtonItemCount());
				for (int i=0; i < list.getButtonItemCount(); i++) {
					ButtonItem button = list.getButtonItem(i);

					int buttonNum = Integer.parseInt(button.getButton());
					int module = (buttonNum & 0x700) >> 8;
					buttonNum = buttonNum & 0xFF;

					// send terminal module buttons to the frame
					if (module == 1)
						termList.addButtonItem(button);

					String label = "";

					try {
						label = ButtonTypes.getButtonTypes(Integer.parseInt(button.getButtonFunction())).getName();
					} catch (Exception e) {
						label = "Unknown";
					}

					System.out.println("Button: [module: " + module + " number: " + buttonNum  + "\tfunction: " + button.getButtonFunction() + "\tname: " + label + "]");
				}

			} catch (Exception e) {
				e.printStackTrace();
			}
		}

		public void registerFailed(RegisterFailedEvent event) {
			System.out.println("Softphone registerFailed: " + event.getReason());
			System.exit(0);
		}

		public void unregistered(UnregisterEvent event) {
			System.out.println("Softphone unregistered");
			isRegistered = false;
			System.exit(0);
		}
	}

	/**
	 * CallControlListener implementation to capture call events and UCID
	 */
	private class MyCallControlListener implements CallControlListener {

		@Override
		public void delivered(DeliveredEvent event) {
			// ==================== 修改開始 (註解) ====================
			// 根據您的要求，此處的邏輯已被註解掉，以避免在通話接通前就更新 UCID。
			// 這樣可以防止在多線通話場景下，新來電的 UCID 覆蓋掉正在通話中的 UCID。
			System.out.println("【DMCC】收到 Delivered 事件 (已忽略 UCID 更新)");
			/*
			try {
				String callId = event.getConnection() != null ? event.getConnection().getCallID() : "N/A";
				String callingDevice = "Unknown";
				String calledDevice = "Unknown";

				if (event.getCallingDevice() != null && event.getCallingDevice().getDeviceIdentifier() != null) {
					callingDevice = event.getCallingDevice().getDeviceIdentifier().getContent();
				}
				if (event.getCalledDevice() != null && event.getCalledDevice().getDeviceIdentifier() != null) {
					calledDevice = event.getCalledDevice().getDeviceIdentifier().getContent();
				}

				// Store UCID for use in media recording
				// currentUcid = callId;  // <-- 已註解

				// If speaker already started (mediaStarted fired first), update UCID immediately
				if (speaker instanceof TutorialSpeaker && callId != null && !callId.isEmpty()) {
					((TutorialSpeaker) speaker).setUcid(callId);
					System.out.println(">>> [DELIVERED] UCID '" + callId + "' set to existing TutorialSpeaker");
				}

				System.out.println("========================================");
				System.out.println("【DMCC】來電事件 (Delivered)");
				System.out.println("  Call ID (UCID): " + callId);
				System.out.println("  主叫號碼: " + callingDevice);
				System.out.println("  被叫號碼: " + calledDevice);
				System.out.println("========================================");
			} catch (Exception e) {
				System.err.println("Error processing delivered event: " + e.getMessage());
				e.printStackTrace();
			}
			*/
			// ==================== 修改結束 ====================
		}

		@Override
		public void established(EstablishedEvent event) {
			// ==================== 修改開始 (強化邏輯) ====================
			// 這是現在更新 UCID 的主要地方。當通話被實際接聽時，這個事件會被觸發。
			// 我們在這裡捕獲 UCID，並將其設置為當前的活動 UCID。
			try {
				String callId = event.getEstablishedConnection() != null ? event.getEstablishedConnection().getCallID() : "N/A";

				System.out.println("========================================");
				System.out.println("【DMCC】通話建立事件 (Established) - 執行中...");

				if (!"N/A".equals(callId)) {
					currentUcid = callId; // 更新當前 UCID
					String answeringDevice = "Unknown";

					if (event.getAnsweringDevice() != null && event.getAnsweringDevice().getDeviceIdentifier() != null) {
						answeringDevice = event.getAnsweringDevice().getDeviceIdentifier().getContent();
					}

					System.out.println("  ✅ 成功捕獲 Call ID (UCID): " + currentUcid);
					System.out.println("  應答設備: " + answeringDevice);
					System.out.println("  [currentUcid] 變數已更新為: " + currentUcid);

					// *** 關鍵修改：如果 speaker 已經啟動（mediaStarted 先觸發），立即更新 UCID ***
					if (speaker instanceof TutorialSpeaker) {
						((TutorialSpeaker) speaker).setUcid(callId);
						System.out.println("  >>> [ESTABLISHED] UCID '" + callId + "' 已設定到 TutorialSpeaker");
					}

					// *** 同時更新 recordingUcid，確保錄音檔案使用正確的 UCID ***
					recordingUcid = callId;
					System.out.println("  >>> [錄音 UCID] 快照已更新為: " + recordingUcid);

					// *** 新增：更新 Azure Speech Transcriber 的 callId ***
					// 如果 transcriber 已經啟動（mediaStarted 先觸發），立即更新 callId
					if (transcriber != null) {
						String role = transcriber.getRole();
						String newCallId = callId + "-" + extension + "-" + role;
						transcriber.updateCallId(newCallId);
						System.out.println("  >>> [ESTABLISHED] Transcriber callId 已更新為: " + newCallId);
					}

				} else {
					System.out.println("  ⚠️ 警告: Established 事件中未能獲取 Call ID (UCID)。");
				}

				System.out.println("========================================");

			} catch (Exception e) {
				System.err.println("處理 established 事件時出錯: " + e.getMessage());
				e.printStackTrace();
			}
			// ==================== 修改結束 ====================
		}

		// Implement other required methods with minimal logging
		@Override
		public void bridged(BridgedEvent event) {
			// Optional: Log bridged events if needed
		}

		@Override
		public void callCleared(CallClearedEvent event) {
			try {
				String callId = event.getClearedCall() != null ? event.getClearedCall().getCallID() : "N/A";
				System.out.println("========================================");
				System.out.println("【DMCC】通話清除 (Call Cleared) - Call ID: " + callId);

				// *** 注意：錄音合併已移至 mediaStopped 事件 ***
				// callCleared 在某些場景中可能不會被觸發，因此不再依賴此事件進行合併
				// 如果 recordingUcid 還存在，表示 mediaStopped 可能沒有被觸發，這裡作為備份機制
				if (recordingUcid != null && !recordingUcid.isEmpty()) {
					System.out.println(">>> [WavMerger] ⚠️ 注意：recordingUcid 仍存在，mediaStopped 可能未觸發");
					System.out.println(">>> [WavMerger] 作為備份，在此執行合併");
					System.out.println(">>> [WavMerger] 使用錄音快照 UCID: " + recordingUcid + " (事件 CallID 為: " + callId + ")");

					try {
						com.example.jtapi_develop.media.WavMerger.mergeCallRecordings(recordingUcid, extension);
						System.out.println(">>> [WavMerger] ✅ 錄音合併完成(備份機制)");
					} catch (Exception mergeEx) {
						System.err.println(">>> [WavMerger] ❌ 錄音合併失敗: " + mergeEx.getMessage());
						mergeEx.printStackTrace();
					}

					// 合併 TXT 檔案
					try {
						String mergedFilePath = com.example.jtapi_develop.media.TxtMerger.mergeCallTranscripts(recordingUcid, extension);
						System.out.println(">>> [TxtMerger] ✅ 轉錄合併完成(備份機制)");
						System.out.println(">>> [TxtMerger] 返回的檔案路徑: " + mergedFilePath);

						// 自動生成 AI 摘要 (只由 agent 進程執行，避免重複)
						if (mergedFilePath != null) {
							// 檢查是否為 agent 進程
							boolean isAgentProcess = "MAIN_STATION_ONLY".equals(mediaContent);
							System.out.println(">>> [OpenAI] 當前進程類型: " + mediaContent + " (isAgentProcess: " + isAgentProcess + ")");

							if (isAgentProcess) {
								// 等待 1.5 秒讓檔案確實寫入磁碟
								System.out.println(">>> [OpenAI] ⏳ 等待 1.5 秒確保檔案寫入完成...");
								Thread.sleep(1500);
								System.out.println(">>> [OpenAI] ✅ 等待完成，準備呼叫 generateSummaryIfEnabled()...");

								try {
									com.example.jtapi_develop.media.OpenAISummaryHelper.generateSummaryIfEnabled(mergedFilePath, extension);
									System.out.println(">>> [OpenAI] 📝 generateSummaryIfEnabled() 呼叫完成");
								} catch (Throwable t) {
									System.err.println(">>> [OpenAI] ❌ generateSummaryIfEnabled() 發生嚴重錯誤:");
									System.err.println(">>> [OpenAI] 錯誤類型: " + t.getClass().getName());
									System.err.println(">>> [OpenAI] 錯誤訊息: " + t.getMessage());
									t.printStackTrace();
								}
							} else {
								System.out.println(">>> [OpenAI] ⚠️ 非 agent 進程，跳過摘要生成 (由 agent 進程統一處理)");
							}
						} else {
							System.out.println(">>> [OpenAI] ⚠️ mergedFilePath 為 null，跳過摘要生成");
						}
					} catch (InterruptedException e) {
						System.err.println(">>> [OpenAI] ⚠️ 等待中斷: " + e.getMessage());
						Thread.currentThread().interrupt();
					} catch (Exception mergeEx) {
						System.err.println(">>> [TxtMerger] ❌ 轉錄合併失敗: " + mergeEx.getMessage());
						mergeEx.printStackTrace();
					}

					// 清除 recordingUcid，準備下一通電話
					recordingUcid = null;
					System.out.println(">>> [WavMerger] 錄音 UCID 已清除，準備下一通電話");
				} else {
					System.out.println(">>> [CallCleared] recordingUcid 為空，錄音已在 mediaStopped 中處理");
				}

				System.out.println("========================================");
			} catch (Exception e) {
				System.err.println("Error processing call cleared event: " + e.getMessage());
				e.printStackTrace();
			}
		}

		@Override
		public void conferenced(ConferencedEvent event) {
			try {
				System.out.println("========================================");
				System.out.println("【DMCC】會議建立 (Conferenced) - 執行中...");
				System.out.println("  ⚠️ 注意: ConferencedEvent 不提供 getConferencedConnection() 方法");
				System.out.println("  ⚠️ UCID 將維持現有值: " + recordingUcid);
				System.out.println("========================================");

				// *** 注意：ConferencedEvent API 不提供 getConferencedConnection() 方法 ***
				// 根據 ECMA CSTA 標準,conferenced 事件沒有直接獲取 Connection 的方法
				// 我們保持現有的 recordingUcid 不變,因為會議通話應該延續原有通話的 UCID
				// 如果需要更新 UCID,應該從其他事件 (如 mediaStarted 或 established) 獲取

				/*
				// 以下代碼因 API 不支援而被註解
				String callId = null;
				if (event.getConferencedConnection() != null) {
					callId = event.getConferencedConnection().getCallID();
				}

				if (callId != null && !"N/A".equals(callId)) {
					currentUcid = callId;
					recordingUcid = callId;
					System.out.println("  ✅ 成功捕獲 Call ID (UCID): " + callId);
					System.out.println("  [currentUcid] 變數已更新為: " + currentUcid);
					System.out.println("  >>> [錄音 UCID] 快照已更新為: " + recordingUcid);

					if (speaker instanceof TutorialSpeaker) {
						((TutorialSpeaker) speaker).setUcid(callId);
						System.out.println("  >>> [CONFERENCED] UCID '" + callId + "' 已設定到 TutorialSpeaker");
					}
				} else {
					System.out.println("  ⚠️ 警告: Conferenced 事件中未能獲取 Call ID (UCID)。");
				}
				*/

			} catch (Exception e) {
				System.err.println("Error processing conferenced event: " + e.getMessage());
				e.printStackTrace();
			}
		}

		@Override
		public void connectionCleared(ConnectionClearedEvent event) {
			try {
				String eventCallId = event.getDroppedConnection() != null ? event.getDroppedConnection().getCallID() : "N/A";
				System.out.println("【DMCC】連接清除 (Connection Cleared) - Event Call ID: " + eventCallId);

				// *** 注意：在三方會議或轉接場景中，connectionCleared 可能會被觸發多次 ***
				// 我們不能在第一次就清空 recordingUcid，否則後續的 connectionCleared 就無法合併
				// 因此我們只記錄事件，不立即觸發合併
				System.out.println(">>> [Connection Cleared] 連接已清除，等待 callCleared 事件進行最終合併");
				System.out.println(">>> [Connection Cleared] 當前 recordingUcid: " + recordingUcid);

			} catch (Exception e) {
				System.err.println("Error processing connection cleared event: " + e.getMessage());
			}
		}

		@Override
		public void digitsDialed(DigitsDialedEvent event) {
			// Optional: Log dialed digits if needed
		}

		@Override
		public void diverted(DivertedEvent event) {
			// Optional: Log diverted calls if needed
		}

		@Override
		public void failed(FailedEvent event) {
			try {
				String callId = event.getFailedConnection() != null ? event.getFailedConnection().getCallID() : "N/A";
				System.out.println("【DMCC】通話失敗 (Failed) - Call ID: " + callId);
			} catch (Exception e) {
				System.err.println("Error processing failed event: " + e.getMessage());
			}
		}

		@Override
		public void held(HeldEvent event) {
			// Optional: Log held calls if needed
		}

		@Override
		public void networkCapabilitiesChanged(NetworkCapabilitiesChangedEvent event) {
			// Optional: Log network capability changes if needed
		}

		@Override
		public void networkReached(NetworkReachedEvent event) {
			// Optional: Log network reached events if needed
		}

		@Override
		public void offered(OfferedEvent event) {
			// Optional: Log offered calls if needed
		}

		@Override
		public void originated(OriginatedEvent event) {
			try {
				String callId = event.getOriginatedConnection() != null ? event.getOriginatedConnection().getCallID() : "N/A";
				System.out.println("【DMCC】發起通話 (Originated) - Call ID: " + callId);
			} catch (Exception e) {
				System.err.println("Error processing originated event: " + e.getMessage());
			}
		}

		@Override
		public void queued(QueuedEvent event) {
			// Optional: Log queued calls if needed
		}

		@Override
		public void retrieved(RetrievedEvent event) {
			try {
				String callId = event.getRetrievedConnection() != null ? event.getRetrievedConnection().getCallID() : "N/A";

				System.out.println("========================================");
				System.out.println("【DMCC】通話取回 (Retrieved/Unhold) - 執行中...");

				if (!"N/A".equals(callId)) {
					// 更新當前 UCID
					currentUcid = callId;

					// *** 關鍵修正：同時更新 recordingUcid ***
					// 這樣在 connectionCleared 時才能用正確的 UCID 合併
					recordingUcid = callId;

					System.out.println("  ✅ 成功捕獲 Call ID (UCID): " + callId);
					System.out.println("  [currentUcid] 變數已更新為: " + currentUcid);
					System.out.println("  >>> [錄音 UCID] 快照已更新為: " + recordingUcid);

					// 更新 TutorialSpeaker 的 UCID
					if (speaker instanceof TutorialSpeaker) {
						((TutorialSpeaker) speaker).setUcid(callId);
						System.out.println("  >>> [RETRIEVED] UCID '" + callId + "' 已設定到 TutorialSpeaker");
					}
				} else {
					System.out.println("  ⚠️ 警告: Retrieved 事件中未能獲取 Call ID (UCID)。");
				}

				System.out.println("========================================");
			} catch (Exception e) {
				System.err.println("Error processing retrieved event: " + e.getMessage());
				e.printStackTrace();
			}
		}

		@Override
		public void serviceInitiated(ServiceInitiatedEvent event) {
			// Optional: Log service initiated events if needed
		}

		@Override
		public void transferred(TransferedEvent event) {
			try {
				System.out.println("========================================");
				System.out.println("【DMCC】轉接完成 (Transferred) - 執行中...");
				System.out.println("  ⚠️ 注意: TransferedEvent 不提供 getTransferedConnection() 方法");
				System.out.println("  ⚠️ UCID 將維持現有值: " + recordingUcid);
				System.out.println("========================================");

				// *** 注意：TransferedEvent API 不提供 getTransferedConnection() 方法 ***
				// 根據 ECMA CSTA 標準,transferred 事件沒有直接獲取 Connection 的方法
				// 我們保持現有的 recordingUcid 不變,因為轉接後的通話應該延續原有通話的 UCID
				// 如果需要更新 UCID,應該從其他事件 (如 mediaStarted 或 established) 獲取

				/*
				// 以下代碼因 API 不支援而被註解
				String callId = null;
				if (event.getTransferedConnection() != null) {
					callId = event.getTransferedConnection().getCallID();
				}

				if (callId != null && !"N/A".equals(callId)) {
					currentUcid = callId;
					recordingUcid = callId;
					System.out.println("  ✅ 成功捕獲 Call ID (UCID): " + callId);
					System.out.println("  [currentUcid] 變數已更新為: " + currentUcid);
					System.out.println("  >>> [錄音 UCID] 快照已更新為: " + recordingUcid);

					if (speaker instanceof TutorialSpeaker) {
						((TutorialSpeaker) speaker).setUcid(callId);
						System.out.println("  >>> [TRANSFERRED] UCID '" + callId + "' 已設定到 TutorialSpeaker");
					}
				} else {
					System.out.println("  ⚠️ 警告: Transferred 事件中未能獲取 Call ID (UCID)。");
				}
				*/

			} catch (Exception e) {
				System.err.println("Error processing transferred event: " + e.getMessage());
				e.printStackTrace();
			}
		}

		@Override
		public void enteredDigits(EnteredDigitsEvent event) {
			// Optional: Log entered digits if needed
		}

		@Override
		public void serviceObserveStateChanged(ServiceObserveStateEvent event) {
			// Optional: Log service observe state changes if needed
		}

		@Override
		public void terminated() {
			System.out.println("【DMCC】CallControlListener terminated");
		}
	}


	private class MyPhysicalDeviceListener extends PhysicalDeviceAdapter {

		/**
		 * Method is fired when a Display update is received
		 *
		 * @param event
		 *            the DisplayUpdatedEvent
		 */
		public void displayUpdated(DisplayUpdatedEvent event) {

			System.out.println("displayUpdate: for:" + extension + "'"
				+ event.getContentsOfDisplay() + "'");

			//	show the extension if the display is blank
			String display = "";
			if (event.getContentsOfDisplay() != null && !event.getContentsOfDisplay().equals("")){
				display = event.getContentsOfDisplay();
				removeSpaces(display);
			}
			if("".equals(display))
			{
				display = extension;
			}

			System.out.println("Display text: " + display);
		}

		/**
		 * Method is fired when a LampMode update is received
		 *
		 * @param event
		 *            the received LampModeEvent
		 */
		public void lampUpdated(LampModeEvent event) {
			int lamp = Integer.parseInt(event.getLamp());
			int module = (lamp & 0x700) >> 8;
			int newLampState = event.getLampMode().intValue();
			lamp = lamp & 0xFF;
			boolean green = false;
			String lampType = "red  ";
			if (event.getLampColor().intValue() == 3) {
				green = true;
				lampType = "green";
			}
			String[] state = { "BROKENFLUTTER", "FLUTTER", "OFF", "STEADY",
					"WINK", "XXXXX", "INVERTEDWINK", "FLASH", "INVERTEDFLASH" };

			String lampState = "UNKNOWN";

			if (event.getLampMode() < 8) {
				lampState = state[newLampState];
			}
			// we only care about rendering terminal module lamps to the screen
			if (module == 1) {
				if (green) {
					if (CurrentGreenLampsState[lamp] != newLampState) {
						CurrentGreenLampsState[lamp] = newLampState;
					}
				} else {
					if (CurrentRedLampsState[lamp] != newLampState) {
						CurrentRedLampsState[lamp] = newLampState;
					}
				}
			}

			System.out.println(" lampUpdate [module: " + module
					+ " buttonNum: " + lamp + " lampType: " + lampType
					+ " state: " + lampState + "]");
		}

		/**
		 * Method is fired when a RingerStatusEvent is received
		 *
		 * @param event
		 *            the received RingerStatusEvent
		 */
		public void ringerStatusUpdated(RingerStatusEvent event) {
			System.out.println("ringerUpdate: " + event.getRingPattern());
		}

		public void hookswitchChanged(HookswitchEvent event) {
			System.out.println("hookswitchUpdate: "
					+ event.getHookswitchOnHook());
		}

		public void serviceLinkStatusChanged(ServiceLinkStatusEvent event) {
            System.out.println("ServiceLinkStatusEvent: "
                   	+ event.getServiceLinkUp());
        }

		private String removeSpaces(String input) {
			if (input == null || input.equals(""))
				return input;
			StringTokenizer tokenizer = new StringTokenizer(input, " ", false);
			String output = "";

			while (tokenizer.hasMoreElements())
				output += tokenizer.nextElement();

			return output;

		}
	}

	public void pushButton(int button) {
		try {
			ButtonPress bpRequest = new ButtonPress();
			bpRequest.setDevice(device);
			bpRequest.setButton(Integer.toString(button));
			deviceServices.pressButton(bpRequest);
		} catch (Exception e) {
			e.printStackTrace();
		}
	}

	/**
	 * This is the Asynchronous Services call back for registration
	 *
	 */
	private class MyAsyncRegistrationCallback implements AsynchronousCallback {
		/**
		 * Handle the asynchronous response from a registration request
		 *
		 * @param response
		 *            the response to a registration request
		 */
		public void handleResponse(Object response) {

			if (response.getClass().getName().equals(RegisterTerminalResponse.class.getName())) {
				RegisterTerminalResponse regResp = (RegisterTerminalResponse) response;

				System.out.println(" response code " + regResp.getCode());
				if (regResp.getCode().equals(RegistrationConstants.NORMAL_REGISTER)) {
					registered(regResp);
				} else {
					registerFailed(regResp);
				}
			}
			else {
				System.out.println("This is bad. Asynchronous response is not of valid type: " + response);
			}

		}

		/**
		 * Handle the Exception from a registration request
		 *
		 * @param exception
		 *            An Asynchronous Exception thrown in response to a
		 *            registration request
		 */
		public void handleException(Throwable exception) {

			System.out.println("Received Asynchronous Exception from Server. The stack trace from the Server is as follows");
			exception.printStackTrace();
			System.out.println("Terminating application");
			cleanup();
			System.exit(0);
		}

		/**
		 * This method is called when the extension has successfully been
		 * registered with Communication Manager. The only action that is taken
		 * is a scan of the buttons on the phone to determine which ones are
		 * call appearance buttons. These are used later on to determine when
		 * the call has been established, and when we need to hang up.
		 *
		 * The only interesting piece of data in the registered event is the
		 * extension number of the device that was registered. Since this
		 * application only registers one extension, there is no need to examine
		 * the contents of this message.
		 *
		 * @param resp
		 *            the RegisteredTerminalResponse that contains information
		 *            about the registration.
		 *
		 * Note: All the responses/events are delivered on one thread. This
		 * guarantees sequential processing of events/responses. However if the
		 * processing of an response involves an I/O as this function does, you
		 * may want to process this response in a different thread. One approach
		 * would be to have one separate thread processing events and responses
		 * off of a queue. All Listeners would queue events/responses to this
		 * queue if events/responses are either blocking or require sequential
		 * processing.
		 */

		private void registered(RegisterTerminalResponse response) {
			System.out.println("Softphone registered");
			isRegistered = true;

			GetButtonInformation request = new GetButtonInformation();
			request.setDevice(device);
			try {
				GetButtonInformationResponse resp = deviceServices
				.getButtonInformation(request);
				ButtonList list = resp.getButtonList();
				ButtonList termList = new ButtonList();
				System.out
				.println("Button Count: " + list.getButtonItemCount());
				for (int i = 0; i < list.getButtonItemCount(); i++) {
					ButtonItem button = list.getButtonItem(i);

					int buttonNum = Integer.parseInt(button.getButton());
					int module = (buttonNum & 0x700) >> 8;
				buttonNum = buttonNum & 0xFF;

				// send terminal module buttons to the frame
				if (module == 1)
					termList.addButtonItem(button);

				String label = button.getButtonLabel();


				if("".equals(label))
				{

					try {
						label = ButtonTypes.getButtonTypes(
								Integer.parseInt(button.getButtonFunction()))
								.getName() + " CONSTRUCTED";
					} catch (Exception e) {
						label = "Unknown";
					}
				}

				System.out.println("Button: [ module: " + module
						+ " number: " + buttonNum + "\tfunction: "
						+ button.getButtonFunction() + "\tname: " + label
						+ " ]");
				}

			} catch (Exception e) {
				e.printStackTrace();
			}
			if( getCallInfo )
			{
				GetCallInformationResponse callInformation = null;

				if ( callInfoSvcs != null) {
					GetCallInformation req = new GetCallInformation();
					req.setExtension(extension);
					req.setDevice(device);

					try {
						callInformation = callInfoSvcs.getCallInformation(req);
					} catch (CstaException e) {
						// TODO Auto-generated catch block
						e.printStackTrace();
					}
				}
				if (callInformation !=null) {
					String stationName = callInformation.getStationName();

					System.out.println("User Name: " + stationName);
				}
			}

		}

		/**
		 * This method is called if registration failed. Possible causes of this
		 * are:
		 *
		 * No network connectivity to Communication Manager: Make sure that
		 * network connectivity exists between the connector server and the
		 * Communication Manager IP interface.
		 *
		 * Wrong extension, wrong password: Make sure that the extension number
		 * that is administered in the application.properties file matches an
		 * extension number that is administered on Communication Manager. Make
		 * sure that the password matches that administered for the extension.
		 * Make sure that the "Softphone?" field is set to "y" for that
		 * extension.
		 *
		 * @param resp
		 *            the RegisterTerminalResponse
		 */
		private void registerFailed(RegisterTerminalResponse resp) {
			System.out.println("Registration failed: reason " + resp.getReason());
			System.out.println("Terminating application");
			cleanup();
			System.exit(0);
		}

	}

	/**
	 * This is the Registration listener class. It extends RegistrationAdapter
	 * rather than implementing the RegistrationListener interface. This allows
	 * us to not implement all of the methods in RegistrationListener.
	 */
	private class MyRegistrationListener extends RegistrationAdapter {

		/**
		 * This method is called if the extension has become unregistered with
		 * Communication Manager. This may have occurred as a result of an
		 * unregistration request from the application, or Communication Manager
		 * may have unregistered the extension for other reasons.
		 *
		 * @param event
		 *            the TerminalUnregisteredEvent
		 */
		public void terminalUnregistered(TerminalUnregisteredEvent event) {
			System.out.println("Received unregistered event: reason " + event.getReason());
			System.out.println("Terminating application");
			cleanup();
			System.exit(0);
		}
	}

	/*
	 * This is the Listener for Media Events. These events indicate when the far
	 * end endpoint started or stopped media. Use these events to start or stop
	 * media on the Client Media Stack.
	 */
	private class MyMediaControlListener extends MediaControlAdapter {

		public void mediaStarted(MediaStartEvent startEvent) {
			System.out.println("*** MEDIA STARTED EVENT RECEIVED ***");
			try {

				// Get the Far End RTP/RTCP Address, the codec and the Packet
				// Size from the event.
				InetAddress remoteAddress = InetAddress.getByName(startEvent
						.getRtpAddress().getAddress());
				int remoteRtpPort = startEvent.getRtpAddress().getPort()
						.intValue();
				int remoteRtcpPort = startEvent.getRtcpAddress().getPort()
						.intValue();
				String remoteCodec = startEvent.getCodec();

				MediaEncryption remoteEncryption = new MediaEncryption();
				remoteEncryption.setProtocol(startEvent.getEncryption()
						.getProtocol());
				remoteEncryption.setTransmitKey(startEvent.getEncryption()
						.getTransmitKey());
				remoteEncryption.setReceiveKey(startEvent.getEncryption()
						.getReceiveKey());
				remoteEncryption.setPayloadType(startEvent.getEncryption()
						.getPayloadType().intValue());

				int packetSize = startEvent.getPacketSize().intValue();

				System.out.println(" starting Audio: remote=" + remoteAddress
						+ ":" + remoteRtpPort + ", codec=" + remoteCodec
						+ ", packetsize=" + packetSize + ", protocol="
						+ remoteEncryption.getProtocol());

				// Start Audio on the Client Media Stack
				// with the Far End Audio Information
				audio.start(
						new InetSocketAddress(remoteAddress, remoteRtpPort),
						new InetSocketAddress(remoteAddress, remoteRtcpPort),
						remoteCodec, packetSize, remoteEncryption);

				// ==================== 快照錄音 UCID ====================
				// 在 mediaStarted 時儲存當前的 UCID，用於後續的錄音檔案命名和合併
				System.out.println(">>> [UCID DEBUG] currentUcid from delivered event: " + currentUcid);

				// *** 修正：使用已經由 established/delivered 事件更新過的 recordingUcid ***
				// 如果 recordingUcid 已經有值（由其他事件先設定），就直接使用
				// 否則嘗試從 currentUcid 或 MediaStartEvent 獲取
				String ucid = recordingUcid;  // 優先使用已經設定的 recordingUcid

				if (ucid == null || ucid.isEmpty()) {
					// recordingUcid 還沒設定，嘗試從 currentUcid 獲取
					ucid = currentUcid;
					System.out.println(">>> [UCID DEBUG] recordingUcid is null, using currentUcid: " + ucid);
				} else {
					System.out.println(">>> [UCID DEBUG] ✅ 使用已設定的 recordingUcid: " + ucid);
				}

				// 如果還是沒有，嘗試從 MediaStartEvent 直接獲取
				if (ucid == null || ucid.isEmpty()) {
					System.out.println(">>> [UCID DEBUG] currentUcid is null/empty, trying MediaStartEvent...");
					try {
						if (startEvent.getConnection() != null) {
							ucid = startEvent.getConnection().getCallID();
							System.out.println(">>> [UCID DEBUG] UCID extracted from MediaStartEvent: " + ucid);
						} else {
							System.err.println(">>> [UCID DEBUG] MediaStartEvent.getConnection() returned NULL!");
						}
					} catch (Exception e) {
						System.err.println(">>> [UCID DEBUG] Exception extracting UCID: " + e.getMessage());
						e.printStackTrace();
					}
				}

				// 快照 UCID 用於錄音
				recordingUcid = ucid;
				System.out.println(">>> [錄音 UCID] 快照已儲存: " + recordingUcid);

				// 設定 UCID 到 TutorialSpeaker
				if (speaker instanceof TutorialSpeaker) {
					TutorialSpeaker tutorialSpeaker = (TutorialSpeaker) speaker;
					if (ucid != null && !ucid.isEmpty()) {
						tutorialSpeaker.setUcid(ucid);
						System.out.println(">>> UCID '" + ucid + "' set to TutorialSpeaker.");
					} else {
						String fallbackUcid = "UNKNOWN_" + System.currentTimeMillis();
						tutorialSpeaker.setUcid(fallbackUcid);
						recordingUcid = fallbackUcid;  // 同時更新快照
						System.err.println(">>> WARNING: No UCID available. Using fallback: " + fallbackUcid);
					}
				}
				// =====================================================================

				// ==================== Azure Speech-to-Text Integration ====================
				// Initialize and start Azure Speech transcription
				try {
					// Determine role based on MediaContent setting
					String role = "UNKNOWN";
					if (mediaContent.equalsIgnoreCase("ALL_BUT_MAIN_STATION")) {
						role = "customer";
					} else if (mediaContent.equalsIgnoreCase("MAIN_STATION_ONLY")) {
						role = "agent";
					}

					// *** 關鍵修正：使用 recordingUcid 而不是 ucid ***
					// 這樣可以確保 TXT 檔名跟 WAV 檔名使用相同的 UCID
					// recordingUcid 是在上面剛剛更新過的最新值
					String callId = (recordingUcid != null && !recordingUcid.isEmpty())
						? recordingUcid + "-" + extension + "-" + role
						: "call-" + new SimpleDateFormat("yyyyMMdd-HHmmss-SSS").format(new Date()) + "-" + extension + "-" + role;

					System.out.println(">>> [STT UCID] 使用 recordingUcid 建立 STT 檔名: " + callId);

					System.out.println("========================================");
					System.out.println("Initializing Azure Speech-to-Text");
					System.out.println("Call ID: " + callId);
					System.out.println("Role: " + role);
					System.out.println("Extension: " + extension);
					System.out.println("========================================");

					// Create Azure Speech Transcriber instance with extension for HTTP callback
					transcriber = new AzureSpeechTranscriber(callId, role, extension);

					// Inject transcriber into TutorialSpeaker
					if (speaker instanceof TutorialSpeaker) {
						((TutorialSpeaker) speaker).setTranscriber(transcriber);
						System.out.println(">>> Transcriber successfully injected into Speaker.");
					} else {
						System.err.println(">>> ERROR: Speaker is not a TutorialSpeaker instance. Cannot inject transcriber.");
					}

					// Start real-time transcription
					transcriber.startTranscription();

					System.out.println("========================================");
					System.out.println("Azure Speech-to-Text is now ACTIVE");
					System.out.println("========================================");

				} catch (Exception azureEx) {
					System.err.println("!!! FAILED to initialize Azure Speech-to-Text !!!");
					System.err.println("Error: " + azureEx.getMessage());
					azureEx.printStackTrace();
					// Don't fail the entire call if Azure fails - just continue without transcription
				}
				// ==========================================================================

			} catch (Exception e) {
				e.printStackTrace();
			}

		}

		public void mediaStopped(MediaStopEvent stopEvent) {
			System.out.println("========================================");
			System.out.println("*** MEDIA STOPPED EVENT RECEIVED ***");
			System.out.println("========================================");
			try {
				System.out.println(" stopping Audio");
				// Stop Audio on the Client Media Stack
				audio.stop();

				// ==================== Azure Speech-to-Text Integration ====================
				// Stop and cleanup Azure Speech transcription
				if (transcriber != null) {
					System.out.println("========================================");
					System.out.println("Stopping Azure Speech-to-Text");
					System.out.println("========================================");

					try {
						transcriber.stopTranscription();
						System.out.println(">>> Azure Speech-to-Text stopped successfully.");
					} catch (Exception azureEx) {
						System.err.println(">>> ERROR stopping Azure transcription: " + azureEx.getMessage());
					}

					// Clear transcriber reference for next call
					transcriber = null;
				}
				// ==========================================================================

				// Stop the Speaker, since audio has stopped
        		if (speaker != null)
				    speaker.close();

				// Stop the Microphone, since audio has stopped
        		if (microphone != null)
				    microphone.close();

				// ==================== 錄音合併邏輯 ====================
				// mediaStopped 是最可靠的觸發點，因為它只在媒體真正停止時觸發一次
				// 即使是三方會議或轉接，mediaStopped 也會在通話結束時觸發
				System.out.println("========================================");
				System.out.println(">>> [WavMerger] MediaStopped 事件觸發，準備合併錄音");

				if (recordingUcid != null && !recordingUcid.isEmpty()) {
					System.out.println(">>> [WavMerger] 使用錄音快照 UCID: " + recordingUcid);
					System.out.println(">>> [WavMerger] 開始合併錄音檔案...");

					try {
						com.example.jtapi_develop.media.WavMerger.mergeCallRecordings(recordingUcid, extension);
						System.out.println(">>> [WavMerger] ✅ 錄音合併完成");
					} catch (Exception mergeEx) {
						System.err.println(">>> [WavMerger] ❌ 錄音合併失敗: " + mergeEx.getMessage());
						mergeEx.printStackTrace();
					}

					// 合併 TXT 檔案
					try {
						String mergedFilePath = com.example.jtapi_develop.media.TxtMerger.mergeCallTranscripts(recordingUcid, extension);
						System.out.println(">>> [TxtMerger] ✅ 轉錄合併完成");
						System.out.println(">>> [TxtMerger] 返回的檔案路徑: " + mergedFilePath);

						// 自動生成 AI 摘要 (只由 agent 進程執行，避免重複)
						if (mergedFilePath != null) {
							// 檢查是否為 agent 進程
							boolean isAgentProcess = "MAIN_STATION_ONLY".equals(mediaContent);
							System.out.println(">>> [OpenAI] 當前進程類型: " + mediaContent + " (isAgentProcess: " + isAgentProcess + ")");

							if (isAgentProcess) {
								// 等待 1.5 秒讓檔案確實寫入磁碟
								System.out.println(">>> [OpenAI] ⏳ 等待 1.5 秒確保檔案寫入完成...");
								Thread.sleep(1500);
								System.out.println(">>> [OpenAI] ✅ 等待完成，準備呼叫 generateSummaryIfEnabled()...");

								try {
									com.example.jtapi_develop.media.OpenAISummaryHelper.generateSummaryIfEnabled(mergedFilePath, extension);
									System.out.println(">>> [OpenAI] 📝 generateSummaryIfEnabled() 呼叫完成");
								} catch (Throwable t) {
									System.err.println(">>> [OpenAI] ❌ generateSummaryIfEnabled() 發生嚴重錯誤:");
									System.err.println(">>> [OpenAI] 錯誤類型: " + t.getClass().getName());
									System.err.println(">>> [OpenAI] 錯誤訊息: " + t.getMessage());
									t.printStackTrace();
								}
							} else {
								System.out.println(">>> [OpenAI] ⚠️ 非 agent 進程，跳過摘要生成 (由 agent 進程統一處理)");
							}
						} else {
							System.out.println(">>> [OpenAI] ⚠️ mergedFilePath 為 null，跳過摘要生成");
						}
					} catch (InterruptedException e) {
						System.err.println(">>> [OpenAI] ⚠️ 等待中斷: " + e.getMessage());
						Thread.currentThread().interrupt();
					} catch (Exception mergeEx) {
						System.err.println(">>> [TxtMerger] ❌ 轉錄合併失敗: " + mergeEx.getMessage());
						mergeEx.printStackTrace();
					}

					// 清除 recordingUcid，準備下一通電話
					recordingUcid = null;
					System.out.println(">>> [WavMerger] 錄音 UCID 已清除，準備下一通電話");
				} else {
					System.err.println(">>> [WavMerger] ⚠️ 警告：recordingUcid 為空，無法合併錄音檔案");
					System.err.println(">>> [WavMerger] 這可能是因為 mediaStarted 事件沒有正確設定 UCID");
				}
				System.out.println("========================================");
				// ======================================================

			} catch (IOException e) {
				System.err.println(">>> [MediaStopped] IOException: " + e.getMessage());
				e.printStackTrace();
			}
		}

	}
    /**
     * Method recoverFromTerminatedSession
     * will do all of the required clean up and re-initialization to allow
     * the application to create a new session and continue running. This
     * method can only be called if bootstrap() has already been called.
     *
     * @throws Exception
     *             if the bootstrap() was not previously called.
     */
    public void recoverFromTerminatedSession() throws Exception
    {
        if (reconnectProps != null)
        {
            // Get a handle to the ServiceProvider class.
            csta = ServiceProvider.getServiceProvider(reconnectProps);

            // Re-initialize the station obj.
            station = null;

            station = new AvayaStation();
        	station.init(switchAddr, "", extension, deviceInstance, csta, isMultiple);

            // The first thing that we do is to get a Device ID. The Device ID
            // is used in the requests to the services. Calling this method
            // populates the id field of the Click2Call class.
            device = station.getDeviceID();

            // Add appropriate listeners to listen to events during and after
            // registration.
            addListeners();

            // Registers an extension in shared control mode for use as a
            // CMAPI softphone station (IP_API_A) with Communication Mananger
            // and the connector server. Setting the second parameter to true
            // allows for shared control.
            station.register(password, depMode, mediaMode, teleCommuterExt, e911, forceLogin,
                    localMediaInfo, unicodeScripts, new MyAsyncRegistrationCallback());
        }
        else
        {
            throw new Exception("bootstrap() must be called before recoverFromTerminatedSession()" +
                                " can be called.");
        }
    }

    /**
     * This class implements the methods of the ServiceProviderListener to respond
     * to the server connection and session events.
     */
    private class MyServiceProviderListener implements ServiceProviderListener
    {

        /**
         * Received the server connection down event. Attempt to reconnect,
         * reestablishing the previous session.
         */
        public void serverConnectionDown(ServerConnectionDownEvent event)
        {
            System.out.println("The connection to the server is down because "
                    + event.getReason());

            if (event.getCode() == ServerConnectionDownEvent.DISCONNECT_APP_INITIATED)
            {
                return;
            }

            // Disconnect was not app-initiated, so try to recover the session
    		for (int j=0; j<3; j++) {
                try
                {
                    Thread.sleep(30000);
                    System.out.println("Attempting to reconnect.");
                    csta.reconnect();
                }
                catch (ConnectException ce)
                {
		            continue;
                }
                catch (IOException ce)
                {
		            continue;
                }
                catch (SessionCleanedUpException ex)
                {
                    try
                    {
                        recoverFromTerminatedSession();
                    }
                    catch (Exception e)
                    {
                        System.out.println(
                                "Java Exception - Could not reconnect to the server "
                                    + e);
                        e.printStackTrace(System.out);
                        System.exit(0); // exits to the shutdownThread to perform cleanup
                    }
                }
                catch (Exception e)
                {
                    System.out.println(
                        "Java Exception - Could not reconnect to the server "
                            + e);
                    e.printStackTrace(System.out);
                    System.exit(0); // exits to the shutdownThread to perform cleanup
                }
    		}
        }

        /**
         * Received the server session not active event. Attempt to disconnect
         * and reconnect the connection, reestablishing the previous session.
         */
        public void serverSessionNotActive(ServerSessionNotActiveEvent event)
        {
            System.out.println("The server session is not active because "
                    + event.getReason());

            try
            {
                System.out.println("Attempting to disconnect and reconnect.");

                // disconnect from the server and leave the session active
                csta.disconnect(false);
                // reconnect to the server
                Thread.sleep(30000);
                csta.reconnect();
            }
            catch (Exception e)
            {
                System.out.println(
                        "Java Exception - Could not disconnect and "
                        + "reconnect to the server "
                            + e);
                e.printStackTrace(System.out);
                System.exit(0); // exits to the shutdownThread to perform cleanup
            }
        }

        /**
         * Received the server session terminated event.  An attempt will be made to
         * establish a new session.
         *
         *
         */
        public void serverSessionTerminated(ServerSessionTerminatedEvent event)
        {
            System.out.println("The server session has terminated because "
                    + event.getReason());

            if (event.getCode() != ServerSessionTerminatedEvent.SESSION_TERMINATED_APP_INITIATED)
            {
                try
                {
                    System.out.println("Attempting to set up a new session.");

                    recoverFromTerminatedSession();
                }
                catch (CstaException e)
                {
                    System.out.println(
                        "CSTA Exception - Could not restart the app "
                        + e);
                    e.printStackTrace(System.out);
                    System.exit(0); // exits to the shutdownThread to perform cleanup
                }
                catch (Exception e)
                {
                    System.out.println(
                        "Java Exception - Could not reestablish the session because "
                            + e);
                    e.printStackTrace(System.out);
                    System.exit(0); // exits to the shutdownThread to perform cleanup
                }
            }
        }

    }

}
