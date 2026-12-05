/**
 * SPDX-License-Identifier: EPL-2.0
 */
package com.humanfactor.emf.partitioning.internal.bookkeeping;

import java.util.Collection;

import org.eclipse.emf.common.notify.Notification;
import org.eclipse.emf.common.notify.NotificationChain;

import org.eclipse.emf.common.util.EList;

import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.InternalEObject;

import org.eclipse.emf.ecore.impl.ENotificationImpl;
import org.eclipse.emf.ecore.impl.MinimalEObjectImpl;

import org.eclipse.emf.ecore.util.EObjectWithInverseResolvingEList;
import org.eclipse.emf.ecore.util.InternalEList;

/**
 * <!-- begin-user-doc -->
 * A representation of the model object '<em><b>Partition Record</b></em>'.
 * <!-- end-user-doc -->
 *
 * <p>
 * The following features are supported:
 * </p>
 * <ul>
 *   <li>{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getId <em>Id</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getPartition <em>Partition</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getKeyedRoot <em>Keyed Root</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getModel <em>Model</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getState <em>State</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getRoot <em>Root</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getStoreToken <em>Store Token</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getVersion <em>Version</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#isPinned <em>Pinned</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getHolds <em>Holds</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getContainedIn <em>Contained In</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getContains <em>Contains</em>}</li>
 * </ul>
 *
 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getPartitionRecord()
 * @model kind="class"
 * @generated
 */
public class PartitionRecord extends MinimalEObjectImpl.Container implements EObject {
	/**
	 * The default value of the '{@link #getId() <em>Id</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getId()
	 * @generated
	 * @ordered
	 */
	protected static final String ID_EDEFAULT = null;

	/**
	 * The cached value of the '{@link #getId() <em>Id</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getId()
	 * @generated
	 * @ordered
	 */
	protected String id = ID_EDEFAULT;

	/**
	 * The default value of the '{@link #getPartition() <em>Partition</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getPartition()
	 * @generated
	 * @ordered
	 */
	protected static final Object PARTITION_EDEFAULT = null;

	/**
	 * The cached value of the '{@link #getPartition() <em>Partition</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getPartition()
	 * @generated
	 * @ordered
	 */
	protected Object partition = PARTITION_EDEFAULT;

	/**
	 * The default value of the '{@link #getKeyedRoot() <em>Keyed Root</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getKeyedRoot()
	 * @generated
	 * @ordered
	 */
	protected static final Object KEYED_ROOT_EDEFAULT = null;

	/**
	 * The cached value of the '{@link #getKeyedRoot() <em>Keyed Root</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getKeyedRoot()
	 * @generated
	 * @ordered
	 */
	protected Object keyedRoot = KEYED_ROOT_EDEFAULT;

	/**
	 * The cached value of the '{@link #getModel() <em>Model</em>}' reference.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getModel()
	 * @generated
	 * @ordered
	 */
	protected Model model;

	/**
	 * The default value of the '{@link #getState() <em>State</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getState()
	 * @generated
	 * @ordered
	 */
	protected static final PartitionState STATE_EDEFAULT = PartitionState.NEW;

	/**
	 * The cached value of the '{@link #getState() <em>State</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getState()
	 * @generated
	 * @ordered
	 */
	protected PartitionState state = STATE_EDEFAULT;

	/**
	 * This is true if the State attribute has been set.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 * @ordered
	 */
	protected boolean stateESet;

	/**
	 * The default value of the '{@link #getRoot() <em>Root</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getRoot()
	 * @generated
	 * @ordered
	 */
	protected static final Object ROOT_EDEFAULT = null;

	/**
	 * The cached value of the '{@link #getRoot() <em>Root</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getRoot()
	 * @generated
	 * @ordered
	 */
	protected Object root = ROOT_EDEFAULT;

	/**
	 * The default value of the '{@link #getStoreToken() <em>Store Token</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getStoreToken()
	 * @generated
	 * @ordered
	 */
	protected static final String STORE_TOKEN_EDEFAULT = null;

	/**
	 * The cached value of the '{@link #getStoreToken() <em>Store Token</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getStoreToken()
	 * @generated
	 * @ordered
	 */
	protected String storeToken = STORE_TOKEN_EDEFAULT;

	/**
	 * The default value of the '{@link #getVersion() <em>Version</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getVersion()
	 * @generated
	 * @ordered
	 */
	protected static final long VERSION_EDEFAULT = 0L;

	/**
	 * The cached value of the '{@link #getVersion() <em>Version</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getVersion()
	 * @generated
	 * @ordered
	 */
	protected long version = VERSION_EDEFAULT;

	/**
	 * The default value of the '{@link #isPinned() <em>Pinned</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #isPinned()
	 * @generated
	 * @ordered
	 */
	protected static final boolean PINNED_EDEFAULT = false;

	/**
	 * The cached value of the '{@link #isPinned() <em>Pinned</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #isPinned()
	 * @generated
	 * @ordered
	 */
	protected boolean pinned = PINNED_EDEFAULT;

	/**
	 * The default value of the '{@link #getHolds() <em>Holds</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getHolds()
	 * @generated
	 * @ordered
	 */
	protected static final int HOLDS_EDEFAULT = 0;

	/**
	 * The cached value of the '{@link #getHolds() <em>Holds</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getHolds()
	 * @generated
	 * @ordered
	 */
	protected int holds = HOLDS_EDEFAULT;

	/**
	 * The cached value of the '{@link #getContainedIn() <em>Contained In</em>}' reference.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getContainedIn()
	 * @generated
	 * @ordered
	 */
	protected PartitionRecord containedIn;

	/**
	 * The cached value of the '{@link #getContains() <em>Contains</em>}' reference list.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getContains()
	 * @generated
	 * @ordered
	 */
	protected EList<PartitionRecord> contains;

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	protected PartitionRecord() {
		super();
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	protected EClass eStaticClass() {
		return BookkeepingPackage.Literals.PARTITION_RECORD;
	}

	/**
	 * Returns the value of the '<em><b>Id</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Id</em>' attribute.
	 * @see #setId(String)
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getPartitionRecord_Id()
	 * @model id="true" required="true"
	 * @generated
	 */
	public String getId() {
		return id;
	}

	/**
	 * Sets the value of the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getId <em>Id</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @param newId the new value of the '<em>Id</em>' attribute.
	 * @see #getId()
	 * @generated
	 */
	public void setId(String newId) {
		String oldId = id;
		id = newId;
		if (eNotificationRequired())
			eNotify(new ENotificationImpl(this, Notification.SET, BookkeepingPackage.PARTITION_RECORD__ID, oldId, id));
	}

	/**
	 * Returns the value of the '<em><b>Partition</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Partition</em>' attribute.
	 * @see #setPartition(Object)
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getPartitionRecord_Partition()
	 * @model transient="true"
	 * @generated
	 */
	public Object getPartition() {
		return partition;
	}

	/**
	 * Sets the value of the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getPartition <em>Partition</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @param newPartition the new value of the '<em>Partition</em>' attribute.
	 * @see #getPartition()
	 * @generated
	 */
	public void setPartition(Object newPartition) {
		Object oldPartition = partition;
		partition = newPartition;
		if (eNotificationRequired())
			eNotify(new ENotificationImpl(this, Notification.SET, BookkeepingPackage.PARTITION_RECORD__PARTITION, oldPartition, partition));
	}

	/**
	 * Returns the value of the '<em><b>Keyed Root</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Keyed Root</em>' attribute.
	 * @see #setKeyedRoot(Object)
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getPartitionRecord_KeyedRoot()
	 * @model transient="true"
	 * @generated
	 */
	public Object getKeyedRoot() {
		return keyedRoot;
	}

	/**
	 * Sets the value of the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getKeyedRoot <em>Keyed Root</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @param newKeyedRoot the new value of the '<em>Keyed Root</em>' attribute.
	 * @see #getKeyedRoot()
	 * @generated
	 */
	public void setKeyedRoot(Object newKeyedRoot) {
		Object oldKeyedRoot = keyedRoot;
		keyedRoot = newKeyedRoot;
		if (eNotificationRequired())
			eNotify(new ENotificationImpl(this, Notification.SET, BookkeepingPackage.PARTITION_RECORD__KEYED_ROOT, oldKeyedRoot, keyedRoot));
	}

	/**
	 * Returns the value of the '<em><b>Model</b></em>' reference.
	 * It is bidirectional and its opposite is '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.Model#getPartitions <em>Partitions</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Model</em>' reference.
	 * @see #setModel(Model)
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getPartitionRecord_Model()
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.Model#getPartitions
	 * @model opposite="partitions"
	 * @generated
	 */
	public Model getModel() {
		if (model != null && model.eIsProxy()) {
			InternalEObject oldModel = model;
			model = (Model)eResolveProxy(oldModel);
			if (model != oldModel) {
				if (eNotificationRequired())
					eNotify(new ENotificationImpl(this, Notification.RESOLVE, BookkeepingPackage.PARTITION_RECORD__MODEL, oldModel, model));
			}
		}
		return model;
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	public Model basicGetModel() {
		return model;
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	public NotificationChain basicSetModel(Model newModel, NotificationChain msgs) {
		Model oldModel = model;
		model = newModel;
		if (eNotificationRequired()) {
			ENotificationImpl notification = new ENotificationImpl(this, Notification.SET, BookkeepingPackage.PARTITION_RECORD__MODEL, oldModel, newModel);
			if (msgs == null) msgs = notification; else msgs.add(notification);
		}
		return msgs;
	}

	/**
	 * Sets the value of the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getModel <em>Model</em>}' reference.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @param newModel the new value of the '<em>Model</em>' reference.
	 * @see #getModel()
	 * @generated
	 */
	public void setModel(Model newModel) {
		if (newModel != model) {
			NotificationChain msgs = null;
			if (model != null)
				msgs = model.eInverseRemove(this, BookkeepingPackage.MODEL__PARTITIONS, Model.class, msgs);
			if (newModel != null)
				msgs = newModel.eInverseAdd(this, BookkeepingPackage.MODEL__PARTITIONS, Model.class, msgs);
			msgs = basicSetModel(newModel, msgs);
			if (msgs != null) msgs.dispatch();
		}
		else if (eNotificationRequired())
			eNotify(new ENotificationImpl(this, Notification.SET, BookkeepingPackage.PARTITION_RECORD__MODEL, newModel, newModel));
	}

	/**
	 * Returns the value of the '<em><b>State</b></em>' attribute.
	 * The literals are from the enumeration {@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionState}.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>State</em>' attribute.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionState
	 * @see #isSetState()
	 * @see #unsetState()
	 * @see #setState(PartitionState)
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getPartitionRecord_State()
	 * @model unsettable="true"
	 * @generated
	 */
	public PartitionState getState() {
		return state;
	}

	/**
	 * Sets the value of the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getState <em>State</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @param newState the new value of the '<em>State</em>' attribute.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionState
	 * @see #isSetState()
	 * @see #unsetState()
	 * @see #getState()
	 * @generated
	 */
	public void setState(PartitionState newState) {
		PartitionState oldState = state;
		state = newState == null ? STATE_EDEFAULT : newState;
		boolean oldStateESet = stateESet;
		stateESet = true;
		if (eNotificationRequired())
			eNotify(new ENotificationImpl(this, Notification.SET, BookkeepingPackage.PARTITION_RECORD__STATE, oldState, state, !oldStateESet));
	}

	/**
	 * Unsets the value of the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getState <em>State</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #isSetState()
	 * @see #getState()
	 * @see #setState(PartitionState)
	 * @generated
	 */
	public void unsetState() {
		PartitionState oldState = state;
		boolean oldStateESet = stateESet;
		state = STATE_EDEFAULT;
		stateESet = false;
		if (eNotificationRequired())
			eNotify(new ENotificationImpl(this, Notification.UNSET, BookkeepingPackage.PARTITION_RECORD__STATE, oldState, STATE_EDEFAULT, oldStateESet));
	}

	/**
	 * Returns whether the value of the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getState <em>State</em>}' attribute is set.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return whether the value of the '<em>State</em>' attribute is set.
	 * @see #unsetState()
	 * @see #getState()
	 * @see #setState(PartitionState)
	 * @generated
	 */
	public boolean isSetState() {
		return stateESet;
	}

	/**
	 * Returns the value of the '<em><b>Root</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Root</em>' attribute.
	 * @see #setRoot(Object)
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getPartitionRecord_Root()
	 * @model transient="true"
	 * @generated
	 */
	public Object getRoot() {
		return root;
	}

	/**
	 * Sets the value of the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getRoot <em>Root</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @param newRoot the new value of the '<em>Root</em>' attribute.
	 * @see #getRoot()
	 * @generated
	 */
	public void setRoot(Object newRoot) {
		Object oldRoot = root;
		root = newRoot;
		if (eNotificationRequired())
			eNotify(new ENotificationImpl(this, Notification.SET, BookkeepingPackage.PARTITION_RECORD__ROOT, oldRoot, root));
	}

	/**
	 * Returns the value of the '<em><b>Store Token</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Store Token</em>' attribute.
	 * @see #setStoreToken(String)
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getPartitionRecord_StoreToken()
	 * @model
	 * @generated
	 */
	public String getStoreToken() {
		return storeToken;
	}

	/**
	 * Sets the value of the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getStoreToken <em>Store Token</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @param newStoreToken the new value of the '<em>Store Token</em>' attribute.
	 * @see #getStoreToken()
	 * @generated
	 */
	public void setStoreToken(String newStoreToken) {
		String oldStoreToken = storeToken;
		storeToken = newStoreToken;
		if (eNotificationRequired())
			eNotify(new ENotificationImpl(this, Notification.SET, BookkeepingPackage.PARTITION_RECORD__STORE_TOKEN, oldStoreToken, storeToken));
	}

	/**
	 * Returns the value of the '<em><b>Version</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Version</em>' attribute.
	 * @see #setVersion(long)
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getPartitionRecord_Version()
	 * @model
	 * @generated
	 */
	public long getVersion() {
		return version;
	}

	/**
	 * Sets the value of the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getVersion <em>Version</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @param newVersion the new value of the '<em>Version</em>' attribute.
	 * @see #getVersion()
	 * @generated
	 */
	public void setVersion(long newVersion) {
		long oldVersion = version;
		version = newVersion;
		if (eNotificationRequired())
			eNotify(new ENotificationImpl(this, Notification.SET, BookkeepingPackage.PARTITION_RECORD__VERSION, oldVersion, version));
	}

	/**
	 * Returns the value of the '<em><b>Pinned</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Pinned</em>' attribute.
	 * @see #setPinned(boolean)
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getPartitionRecord_Pinned()
	 * @model
	 * @generated
	 */
	public boolean isPinned() {
		return pinned;
	}

	/**
	 * Sets the value of the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#isPinned <em>Pinned</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @param newPinned the new value of the '<em>Pinned</em>' attribute.
	 * @see #isPinned()
	 * @generated
	 */
	public void setPinned(boolean newPinned) {
		boolean oldPinned = pinned;
		pinned = newPinned;
		if (eNotificationRequired())
			eNotify(new ENotificationImpl(this, Notification.SET, BookkeepingPackage.PARTITION_RECORD__PINNED, oldPinned, pinned));
	}

	/**
	 * Returns the value of the '<em><b>Holds</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Holds</em>' attribute.
	 * @see #setHolds(int)
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getPartitionRecord_Holds()
	 * @model
	 * @generated
	 */
	public int getHolds() {
		return holds;
	}

	/**
	 * Sets the value of the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getHolds <em>Holds</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @param newHolds the new value of the '<em>Holds</em>' attribute.
	 * @see #getHolds()
	 * @generated
	 */
	public void setHolds(int newHolds) {
		int oldHolds = holds;
		holds = newHolds;
		if (eNotificationRequired())
			eNotify(new ENotificationImpl(this, Notification.SET, BookkeepingPackage.PARTITION_RECORD__HOLDS, oldHolds, holds));
	}

	/**
	 * Returns the value of the '<em><b>Contained In</b></em>' reference.
	 * It is bidirectional and its opposite is '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getContains <em>Contains</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Contained In</em>' reference.
	 * @see #setContainedIn(PartitionRecord)
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getPartitionRecord_ContainedIn()
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getContains
	 * @model opposite="contains"
	 * @generated
	 */
	public PartitionRecord getContainedIn() {
		if (containedIn != null && containedIn.eIsProxy()) {
			InternalEObject oldContainedIn = containedIn;
			containedIn = (PartitionRecord)eResolveProxy(oldContainedIn);
			if (containedIn != oldContainedIn) {
				if (eNotificationRequired())
					eNotify(new ENotificationImpl(this, Notification.RESOLVE, BookkeepingPackage.PARTITION_RECORD__CONTAINED_IN, oldContainedIn, containedIn));
			}
		}
		return containedIn;
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	public PartitionRecord basicGetContainedIn() {
		return containedIn;
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	public NotificationChain basicSetContainedIn(PartitionRecord newContainedIn, NotificationChain msgs) {
		PartitionRecord oldContainedIn = containedIn;
		containedIn = newContainedIn;
		if (eNotificationRequired()) {
			ENotificationImpl notification = new ENotificationImpl(this, Notification.SET, BookkeepingPackage.PARTITION_RECORD__CONTAINED_IN, oldContainedIn, newContainedIn);
			if (msgs == null) msgs = notification; else msgs.add(notification);
		}
		return msgs;
	}

	/**
	 * Sets the value of the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getContainedIn <em>Contained In</em>}' reference.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @param newContainedIn the new value of the '<em>Contained In</em>' reference.
	 * @see #getContainedIn()
	 * @generated
	 */
	public void setContainedIn(PartitionRecord newContainedIn) {
		if (newContainedIn != containedIn) {
			NotificationChain msgs = null;
			if (containedIn != null)
				msgs = containedIn.eInverseRemove(this, BookkeepingPackage.PARTITION_RECORD__CONTAINS, PartitionRecord.class, msgs);
			if (newContainedIn != null)
				msgs = newContainedIn.eInverseAdd(this, BookkeepingPackage.PARTITION_RECORD__CONTAINS, PartitionRecord.class, msgs);
			msgs = basicSetContainedIn(newContainedIn, msgs);
			if (msgs != null) msgs.dispatch();
		}
		else if (eNotificationRequired())
			eNotify(new ENotificationImpl(this, Notification.SET, BookkeepingPackage.PARTITION_RECORD__CONTAINED_IN, newContainedIn, newContainedIn));
	}

	/**
	 * Returns the value of the '<em><b>Contains</b></em>' reference list.
	 * The list contents are of type {@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord}.
	 * It is bidirectional and its opposite is '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getContainedIn <em>Contained In</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Contains</em>' reference list.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getPartitionRecord_Contains()
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getContainedIn
	 * @model opposite="containedIn"
	 * @generated
	 */
	public EList<PartitionRecord> getContains() {
		if (contains == null) {
			contains = new EObjectWithInverseResolvingEList<PartitionRecord>(PartitionRecord.class, this, BookkeepingPackage.PARTITION_RECORD__CONTAINS, BookkeepingPackage.PARTITION_RECORD__CONTAINED_IN);
		}
		return contains;
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@SuppressWarnings("unchecked")
	@Override
	public NotificationChain eInverseAdd(InternalEObject otherEnd, int featureID, NotificationChain msgs) {
		switch (featureID) {
			case BookkeepingPackage.PARTITION_RECORD__MODEL:
				if (model != null)
					msgs = model.eInverseRemove(this, BookkeepingPackage.MODEL__PARTITIONS, Model.class, msgs);
				return basicSetModel((Model)otherEnd, msgs);
			case BookkeepingPackage.PARTITION_RECORD__CONTAINED_IN:
				if (containedIn != null)
					msgs = containedIn.eInverseRemove(this, BookkeepingPackage.PARTITION_RECORD__CONTAINS, PartitionRecord.class, msgs);
				return basicSetContainedIn((PartitionRecord)otherEnd, msgs);
			case BookkeepingPackage.PARTITION_RECORD__CONTAINS:
				return ((InternalEList<InternalEObject>)(InternalEList<?>)getContains()).basicAdd(otherEnd, msgs);
		}
		return super.eInverseAdd(otherEnd, featureID, msgs);
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public NotificationChain eInverseRemove(InternalEObject otherEnd, int featureID, NotificationChain msgs) {
		switch (featureID) {
			case BookkeepingPackage.PARTITION_RECORD__MODEL:
				return basicSetModel(null, msgs);
			case BookkeepingPackage.PARTITION_RECORD__CONTAINED_IN:
				return basicSetContainedIn(null, msgs);
			case BookkeepingPackage.PARTITION_RECORD__CONTAINS:
				return ((InternalEList<?>)getContains()).basicRemove(otherEnd, msgs);
		}
		return super.eInverseRemove(otherEnd, featureID, msgs);
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public Object eGet(int featureID, boolean resolve, boolean coreType) {
		switch (featureID) {
			case BookkeepingPackage.PARTITION_RECORD__ID:
				return getId();
			case BookkeepingPackage.PARTITION_RECORD__PARTITION:
				return getPartition();
			case BookkeepingPackage.PARTITION_RECORD__KEYED_ROOT:
				return getKeyedRoot();
			case BookkeepingPackage.PARTITION_RECORD__MODEL:
				if (resolve) return getModel();
				return basicGetModel();
			case BookkeepingPackage.PARTITION_RECORD__STATE:
				return getState();
			case BookkeepingPackage.PARTITION_RECORD__ROOT:
				return getRoot();
			case BookkeepingPackage.PARTITION_RECORD__STORE_TOKEN:
				return getStoreToken();
			case BookkeepingPackage.PARTITION_RECORD__VERSION:
				return getVersion();
			case BookkeepingPackage.PARTITION_RECORD__PINNED:
				return isPinned();
			case BookkeepingPackage.PARTITION_RECORD__HOLDS:
				return getHolds();
			case BookkeepingPackage.PARTITION_RECORD__CONTAINED_IN:
				if (resolve) return getContainedIn();
				return basicGetContainedIn();
			case BookkeepingPackage.PARTITION_RECORD__CONTAINS:
				return getContains();
		}
		return super.eGet(featureID, resolve, coreType);
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@SuppressWarnings("unchecked")
	@Override
	public void eSet(int featureID, Object newValue) {
		switch (featureID) {
			case BookkeepingPackage.PARTITION_RECORD__ID:
				setId((String)newValue);
				return;
			case BookkeepingPackage.PARTITION_RECORD__PARTITION:
				setPartition(newValue);
				return;
			case BookkeepingPackage.PARTITION_RECORD__KEYED_ROOT:
				setKeyedRoot(newValue);
				return;
			case BookkeepingPackage.PARTITION_RECORD__MODEL:
				setModel((Model)newValue);
				return;
			case BookkeepingPackage.PARTITION_RECORD__STATE:
				setState((PartitionState)newValue);
				return;
			case BookkeepingPackage.PARTITION_RECORD__ROOT:
				setRoot(newValue);
				return;
			case BookkeepingPackage.PARTITION_RECORD__STORE_TOKEN:
				setStoreToken((String)newValue);
				return;
			case BookkeepingPackage.PARTITION_RECORD__VERSION:
				setVersion((Long)newValue);
				return;
			case BookkeepingPackage.PARTITION_RECORD__PINNED:
				setPinned((Boolean)newValue);
				return;
			case BookkeepingPackage.PARTITION_RECORD__HOLDS:
				setHolds((Integer)newValue);
				return;
			case BookkeepingPackage.PARTITION_RECORD__CONTAINED_IN:
				setContainedIn((PartitionRecord)newValue);
				return;
			case BookkeepingPackage.PARTITION_RECORD__CONTAINS:
				getContains().clear();
				getContains().addAll((Collection<? extends PartitionRecord>)newValue);
				return;
		}
		super.eSet(featureID, newValue);
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public void eUnset(int featureID) {
		switch (featureID) {
			case BookkeepingPackage.PARTITION_RECORD__ID:
				setId(ID_EDEFAULT);
				return;
			case BookkeepingPackage.PARTITION_RECORD__PARTITION:
				setPartition(PARTITION_EDEFAULT);
				return;
			case BookkeepingPackage.PARTITION_RECORD__KEYED_ROOT:
				setKeyedRoot(KEYED_ROOT_EDEFAULT);
				return;
			case BookkeepingPackage.PARTITION_RECORD__MODEL:
				setModel((Model)null);
				return;
			case BookkeepingPackage.PARTITION_RECORD__STATE:
				unsetState();
				return;
			case BookkeepingPackage.PARTITION_RECORD__ROOT:
				setRoot(ROOT_EDEFAULT);
				return;
			case BookkeepingPackage.PARTITION_RECORD__STORE_TOKEN:
				setStoreToken(STORE_TOKEN_EDEFAULT);
				return;
			case BookkeepingPackage.PARTITION_RECORD__VERSION:
				setVersion(VERSION_EDEFAULT);
				return;
			case BookkeepingPackage.PARTITION_RECORD__PINNED:
				setPinned(PINNED_EDEFAULT);
				return;
			case BookkeepingPackage.PARTITION_RECORD__HOLDS:
				setHolds(HOLDS_EDEFAULT);
				return;
			case BookkeepingPackage.PARTITION_RECORD__CONTAINED_IN:
				setContainedIn((PartitionRecord)null);
				return;
			case BookkeepingPackage.PARTITION_RECORD__CONTAINS:
				getContains().clear();
				return;
		}
		super.eUnset(featureID);
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public boolean eIsSet(int featureID) {
		switch (featureID) {
			case BookkeepingPackage.PARTITION_RECORD__ID:
				return ID_EDEFAULT == null ? id != null : !ID_EDEFAULT.equals(id);
			case BookkeepingPackage.PARTITION_RECORD__PARTITION:
				return PARTITION_EDEFAULT == null ? partition != null : !PARTITION_EDEFAULT.equals(partition);
			case BookkeepingPackage.PARTITION_RECORD__KEYED_ROOT:
				return KEYED_ROOT_EDEFAULT == null ? keyedRoot != null : !KEYED_ROOT_EDEFAULT.equals(keyedRoot);
			case BookkeepingPackage.PARTITION_RECORD__MODEL:
				return model != null;
			case BookkeepingPackage.PARTITION_RECORD__STATE:
				return isSetState();
			case BookkeepingPackage.PARTITION_RECORD__ROOT:
				return ROOT_EDEFAULT == null ? root != null : !ROOT_EDEFAULT.equals(root);
			case BookkeepingPackage.PARTITION_RECORD__STORE_TOKEN:
				return STORE_TOKEN_EDEFAULT == null ? storeToken != null : !STORE_TOKEN_EDEFAULT.equals(storeToken);
			case BookkeepingPackage.PARTITION_RECORD__VERSION:
				return version != VERSION_EDEFAULT;
			case BookkeepingPackage.PARTITION_RECORD__PINNED:
				return pinned != PINNED_EDEFAULT;
			case BookkeepingPackage.PARTITION_RECORD__HOLDS:
				return holds != HOLDS_EDEFAULT;
			case BookkeepingPackage.PARTITION_RECORD__CONTAINED_IN:
				return containedIn != null;
			case BookkeepingPackage.PARTITION_RECORD__CONTAINS:
				return contains != null && !contains.isEmpty();
		}
		return super.eIsSet(featureID);
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public String toString() {
		if (eIsProxy()) return super.toString();

		StringBuilder result = new StringBuilder(super.toString());
		result.append(" (id: ");
		result.append(id);
		result.append(", partition: ");
		result.append(partition);
		result.append(", keyedRoot: ");
		result.append(keyedRoot);
		result.append(", state: ");
		if (stateESet) result.append(state); else result.append("<unset>");
		result.append(", root: ");
		result.append(root);
		result.append(", storeToken: ");
		result.append(storeToken);
		result.append(", version: ");
		result.append(version);
		result.append(", pinned: ");
		result.append(pinned);
		result.append(", holds: ");
		result.append(holds);
		result.append(')');
		return result.toString();
	}

} // PartitionRecord
