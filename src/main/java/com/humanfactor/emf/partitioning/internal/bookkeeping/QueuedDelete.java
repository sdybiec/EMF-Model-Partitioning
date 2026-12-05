/**
 * SPDX-License-Identifier: EPL-2.0
 */
package com.humanfactor.emf.partitioning.internal.bookkeeping;

import org.eclipse.emf.common.notify.Notification;

import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.InternalEObject;

import org.eclipse.emf.ecore.impl.ENotificationImpl;
import org.eclipse.emf.ecore.impl.MinimalEObjectImpl;

/**
 * <!-- begin-user-doc -->
 * A representation of the model object '<em><b>Queued Delete</b></em>'.
 * <!-- end-user-doc -->
 *
 * <p>
 * The following features are supported:
 * </p>
 * <ul>
 *   <li>{@link com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete#getUri <em>Uri</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete#getPartitionId <em>Partition Id</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete#getModelId <em>Model Id</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete#getToken <em>Token</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete#isChecked <em>Checked</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete#getMergedInto <em>Merged Into</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete#getTargets <em>Targets</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete#getObjects <em>Objects</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete#isCommitted <em>Committed</em>}</li>
 * </ul>
 *
 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getQueuedDelete()
 * @model kind="class"
 * @generated
 */
public class QueuedDelete extends MinimalEObjectImpl.Container implements EObject {
	/**
	 * The default value of the '{@link #getUri() <em>Uri</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getUri()
	 * @generated
	 * @ordered
	 */
	protected static final String URI_EDEFAULT = null;

	/**
	 * The cached value of the '{@link #getUri() <em>Uri</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getUri()
	 * @generated
	 * @ordered
	 */
	protected String uri = URI_EDEFAULT;

	/**
	 * The default value of the '{@link #getPartitionId() <em>Partition Id</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getPartitionId()
	 * @generated
	 * @ordered
	 */
	protected static final String PARTITION_ID_EDEFAULT = null;

	/**
	 * The cached value of the '{@link #getPartitionId() <em>Partition Id</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getPartitionId()
	 * @generated
	 * @ordered
	 */
	protected String partitionId = PARTITION_ID_EDEFAULT;

	/**
	 * The default value of the '{@link #getModelId() <em>Model Id</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getModelId()
	 * @generated
	 * @ordered
	 */
	protected static final String MODEL_ID_EDEFAULT = null;

	/**
	 * The cached value of the '{@link #getModelId() <em>Model Id</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getModelId()
	 * @generated
	 * @ordered
	 */
	protected String modelId = MODEL_ID_EDEFAULT;

	/**
	 * The default value of the '{@link #getToken() <em>Token</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getToken()
	 * @generated
	 * @ordered
	 */
	protected static final String TOKEN_EDEFAULT = null;

	/**
	 * The cached value of the '{@link #getToken() <em>Token</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getToken()
	 * @generated
	 * @ordered
	 */
	protected String token = TOKEN_EDEFAULT;

	/**
	 * The default value of the '{@link #isChecked() <em>Checked</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #isChecked()
	 * @generated
	 * @ordered
	 */
	protected static final boolean CHECKED_EDEFAULT = false;

	/**
	 * The cached value of the '{@link #isChecked() <em>Checked</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #isChecked()
	 * @generated
	 * @ordered
	 */
	protected boolean checked = CHECKED_EDEFAULT;

	/**
	 * The cached value of the '{@link #getMergedInto() <em>Merged Into</em>}' reference.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getMergedInto()
	 * @generated
	 * @ordered
	 */
	protected PartitionRecord mergedInto;

	/**
	 * The default value of the '{@link #getTargets() <em>Targets</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getTargets()
	 * @generated
	 * @ordered
	 */
	protected static final Object TARGETS_EDEFAULT = null;

	/**
	 * The cached value of the '{@link #getTargets() <em>Targets</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getTargets()
	 * @generated
	 * @ordered
	 */
	protected Object targets = TARGETS_EDEFAULT;

	/**
	 * The default value of the '{@link #getObjects() <em>Objects</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getObjects()
	 * @generated
	 * @ordered
	 */
	protected static final Object OBJECTS_EDEFAULT = null;

	/**
	 * The cached value of the '{@link #getObjects() <em>Objects</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getObjects()
	 * @generated
	 * @ordered
	 */
	protected Object objects = OBJECTS_EDEFAULT;

	/**
	 * The default value of the '{@link #isCommitted() <em>Committed</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #isCommitted()
	 * @generated
	 * @ordered
	 */
	protected static final boolean COMMITTED_EDEFAULT = false;

	/**
	 * The cached value of the '{@link #isCommitted() <em>Committed</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #isCommitted()
	 * @generated
	 * @ordered
	 */
	protected boolean committed = COMMITTED_EDEFAULT;

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	protected QueuedDelete() {
		super();
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	protected EClass eStaticClass() {
		return BookkeepingPackage.Literals.QUEUED_DELETE;
	}

	/**
	 * Returns the value of the '<em><b>Uri</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Uri</em>' attribute.
	 * @see #setUri(String)
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getQueuedDelete_Uri()
	 * @model id="true" required="true"
	 * @generated
	 */
	public String getUri() {
		return uri;
	}

	/**
	 * Sets the value of the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete#getUri <em>Uri</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @param newUri the new value of the '<em>Uri</em>' attribute.
	 * @see #getUri()
	 * @generated
	 */
	public void setUri(String newUri) {
		String oldUri = uri;
		uri = newUri;
		if (eNotificationRequired())
			eNotify(new ENotificationImpl(this, Notification.SET, BookkeepingPackage.QUEUED_DELETE__URI, oldUri, uri));
	}

	/**
	 * Returns the value of the '<em><b>Partition Id</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Partition Id</em>' attribute.
	 * @see #setPartitionId(String)
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getQueuedDelete_PartitionId()
	 * @model required="true"
	 * @generated
	 */
	public String getPartitionId() {
		return partitionId;
	}

	/**
	 * Sets the value of the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete#getPartitionId <em>Partition Id</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @param newPartitionId the new value of the '<em>Partition Id</em>' attribute.
	 * @see #getPartitionId()
	 * @generated
	 */
	public void setPartitionId(String newPartitionId) {
		String oldPartitionId = partitionId;
		partitionId = newPartitionId;
		if (eNotificationRequired())
			eNotify(new ENotificationImpl(this, Notification.SET, BookkeepingPackage.QUEUED_DELETE__PARTITION_ID, oldPartitionId, partitionId));
	}

	/**
	 * Returns the value of the '<em><b>Model Id</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Model Id</em>' attribute.
	 * @see #setModelId(String)
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getQueuedDelete_ModelId()
	 * @model required="true"
	 * @generated
	 */
	public String getModelId() {
		return modelId;
	}

	/**
	 * Sets the value of the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete#getModelId <em>Model Id</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @param newModelId the new value of the '<em>Model Id</em>' attribute.
	 * @see #getModelId()
	 * @generated
	 */
	public void setModelId(String newModelId) {
		String oldModelId = modelId;
		modelId = newModelId;
		if (eNotificationRequired())
			eNotify(new ENotificationImpl(this, Notification.SET, BookkeepingPackage.QUEUED_DELETE__MODEL_ID, oldModelId, modelId));
	}

	/**
	 * Returns the value of the '<em><b>Token</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Token</em>' attribute.
	 * @see #setToken(String)
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getQueuedDelete_Token()
	 * @model
	 * @generated
	 */
	public String getToken() {
		return token;
	}

	/**
	 * Sets the value of the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete#getToken <em>Token</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @param newToken the new value of the '<em>Token</em>' attribute.
	 * @see #getToken()
	 * @generated
	 */
	public void setToken(String newToken) {
		String oldToken = token;
		token = newToken;
		if (eNotificationRequired())
			eNotify(new ENotificationImpl(this, Notification.SET, BookkeepingPackage.QUEUED_DELETE__TOKEN, oldToken, token));
	}

	/**
	 * Returns the value of the '<em><b>Checked</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Checked</em>' attribute.
	 * @see #setChecked(boolean)
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getQueuedDelete_Checked()
	 * @model
	 * @generated
	 */
	public boolean isChecked() {
		return checked;
	}

	/**
	 * Sets the value of the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete#isChecked <em>Checked</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @param newChecked the new value of the '<em>Checked</em>' attribute.
	 * @see #isChecked()
	 * @generated
	 */
	public void setChecked(boolean newChecked) {
		boolean oldChecked = checked;
		checked = newChecked;
		if (eNotificationRequired())
			eNotify(new ENotificationImpl(this, Notification.SET, BookkeepingPackage.QUEUED_DELETE__CHECKED, oldChecked, checked));
	}

	/**
	 * Returns the value of the '<em><b>Merged Into</b></em>' reference.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Merged Into</em>' reference.
	 * @see #setMergedInto(PartitionRecord)
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getQueuedDelete_MergedInto()
	 * @model
	 * @generated
	 */
	public PartitionRecord getMergedInto() {
		if (mergedInto != null && mergedInto.eIsProxy()) {
			InternalEObject oldMergedInto = mergedInto;
			mergedInto = (PartitionRecord)eResolveProxy(oldMergedInto);
			if (mergedInto != oldMergedInto) {
				if (eNotificationRequired())
					eNotify(new ENotificationImpl(this, Notification.RESOLVE, BookkeepingPackage.QUEUED_DELETE__MERGED_INTO, oldMergedInto, mergedInto));
			}
		}
		return mergedInto;
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	public PartitionRecord basicGetMergedInto() {
		return mergedInto;
	}

	/**
	 * Sets the value of the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete#getMergedInto <em>Merged Into</em>}' reference.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @param newMergedInto the new value of the '<em>Merged Into</em>' reference.
	 * @see #getMergedInto()
	 * @generated
	 */
	public void setMergedInto(PartitionRecord newMergedInto) {
		PartitionRecord oldMergedInto = mergedInto;
		mergedInto = newMergedInto;
		if (eNotificationRequired())
			eNotify(new ENotificationImpl(this, Notification.SET, BookkeepingPackage.QUEUED_DELETE__MERGED_INTO, oldMergedInto, mergedInto));
	}

	/**
	 * Returns the value of the '<em><b>Targets</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Targets</em>' attribute.
	 * @see #setTargets(Object)
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getQueuedDelete_Targets()
	 * @model transient="true"
	 * @generated
	 */
	public Object getTargets() {
		return targets;
	}

	/**
	 * Sets the value of the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete#getTargets <em>Targets</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @param newTargets the new value of the '<em>Targets</em>' attribute.
	 * @see #getTargets()
	 * @generated
	 */
	public void setTargets(Object newTargets) {
		Object oldTargets = targets;
		targets = newTargets;
		if (eNotificationRequired())
			eNotify(new ENotificationImpl(this, Notification.SET, BookkeepingPackage.QUEUED_DELETE__TARGETS, oldTargets, targets));
	}

	/**
	 * Returns the value of the '<em><b>Objects</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Objects</em>' attribute.
	 * @see #setObjects(Object)
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getQueuedDelete_Objects()
	 * @model transient="true"
	 * @generated
	 */
	public Object getObjects() {
		return objects;
	}

	/**
	 * Sets the value of the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete#getObjects <em>Objects</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @param newObjects the new value of the '<em>Objects</em>' attribute.
	 * @see #getObjects()
	 * @generated
	 */
	public void setObjects(Object newObjects) {
		Object oldObjects = objects;
		objects = newObjects;
		if (eNotificationRequired())
			eNotify(new ENotificationImpl(this, Notification.SET, BookkeepingPackage.QUEUED_DELETE__OBJECTS, oldObjects, objects));
	}

	/**
	 * Returns the value of the '<em><b>Committed</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Committed</em>' attribute.
	 * @see #setCommitted(boolean)
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getQueuedDelete_Committed()
	 * @model
	 * @generated
	 */
	public boolean isCommitted() {
		return committed;
	}

	/**
	 * Sets the value of the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete#isCommitted <em>Committed</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @param newCommitted the new value of the '<em>Committed</em>' attribute.
	 * @see #isCommitted()
	 * @generated
	 */
	public void setCommitted(boolean newCommitted) {
		boolean oldCommitted = committed;
		committed = newCommitted;
		if (eNotificationRequired())
			eNotify(new ENotificationImpl(this, Notification.SET, BookkeepingPackage.QUEUED_DELETE__COMMITTED, oldCommitted, committed));
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public Object eGet(int featureID, boolean resolve, boolean coreType) {
		switch (featureID) {
			case BookkeepingPackage.QUEUED_DELETE__URI:
				return getUri();
			case BookkeepingPackage.QUEUED_DELETE__PARTITION_ID:
				return getPartitionId();
			case BookkeepingPackage.QUEUED_DELETE__MODEL_ID:
				return getModelId();
			case BookkeepingPackage.QUEUED_DELETE__TOKEN:
				return getToken();
			case BookkeepingPackage.QUEUED_DELETE__CHECKED:
				return isChecked();
			case BookkeepingPackage.QUEUED_DELETE__MERGED_INTO:
				if (resolve) return getMergedInto();
				return basicGetMergedInto();
			case BookkeepingPackage.QUEUED_DELETE__TARGETS:
				return getTargets();
			case BookkeepingPackage.QUEUED_DELETE__OBJECTS:
				return getObjects();
			case BookkeepingPackage.QUEUED_DELETE__COMMITTED:
				return isCommitted();
		}
		return super.eGet(featureID, resolve, coreType);
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public void eSet(int featureID, Object newValue) {
		switch (featureID) {
			case BookkeepingPackage.QUEUED_DELETE__URI:
				setUri((String)newValue);
				return;
			case BookkeepingPackage.QUEUED_DELETE__PARTITION_ID:
				setPartitionId((String)newValue);
				return;
			case BookkeepingPackage.QUEUED_DELETE__MODEL_ID:
				setModelId((String)newValue);
				return;
			case BookkeepingPackage.QUEUED_DELETE__TOKEN:
				setToken((String)newValue);
				return;
			case BookkeepingPackage.QUEUED_DELETE__CHECKED:
				setChecked((Boolean)newValue);
				return;
			case BookkeepingPackage.QUEUED_DELETE__MERGED_INTO:
				setMergedInto((PartitionRecord)newValue);
				return;
			case BookkeepingPackage.QUEUED_DELETE__TARGETS:
				setTargets(newValue);
				return;
			case BookkeepingPackage.QUEUED_DELETE__OBJECTS:
				setObjects(newValue);
				return;
			case BookkeepingPackage.QUEUED_DELETE__COMMITTED:
				setCommitted((Boolean)newValue);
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
			case BookkeepingPackage.QUEUED_DELETE__URI:
				setUri(URI_EDEFAULT);
				return;
			case BookkeepingPackage.QUEUED_DELETE__PARTITION_ID:
				setPartitionId(PARTITION_ID_EDEFAULT);
				return;
			case BookkeepingPackage.QUEUED_DELETE__MODEL_ID:
				setModelId(MODEL_ID_EDEFAULT);
				return;
			case BookkeepingPackage.QUEUED_DELETE__TOKEN:
				setToken(TOKEN_EDEFAULT);
				return;
			case BookkeepingPackage.QUEUED_DELETE__CHECKED:
				setChecked(CHECKED_EDEFAULT);
				return;
			case BookkeepingPackage.QUEUED_DELETE__MERGED_INTO:
				setMergedInto((PartitionRecord)null);
				return;
			case BookkeepingPackage.QUEUED_DELETE__TARGETS:
				setTargets(TARGETS_EDEFAULT);
				return;
			case BookkeepingPackage.QUEUED_DELETE__OBJECTS:
				setObjects(OBJECTS_EDEFAULT);
				return;
			case BookkeepingPackage.QUEUED_DELETE__COMMITTED:
				setCommitted(COMMITTED_EDEFAULT);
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
			case BookkeepingPackage.QUEUED_DELETE__URI:
				return URI_EDEFAULT == null ? uri != null : !URI_EDEFAULT.equals(uri);
			case BookkeepingPackage.QUEUED_DELETE__PARTITION_ID:
				return PARTITION_ID_EDEFAULT == null ? partitionId != null : !PARTITION_ID_EDEFAULT.equals(partitionId);
			case BookkeepingPackage.QUEUED_DELETE__MODEL_ID:
				return MODEL_ID_EDEFAULT == null ? modelId != null : !MODEL_ID_EDEFAULT.equals(modelId);
			case BookkeepingPackage.QUEUED_DELETE__TOKEN:
				return TOKEN_EDEFAULT == null ? token != null : !TOKEN_EDEFAULT.equals(token);
			case BookkeepingPackage.QUEUED_DELETE__CHECKED:
				return checked != CHECKED_EDEFAULT;
			case BookkeepingPackage.QUEUED_DELETE__MERGED_INTO:
				return mergedInto != null;
			case BookkeepingPackage.QUEUED_DELETE__TARGETS:
				return TARGETS_EDEFAULT == null ? targets != null : !TARGETS_EDEFAULT.equals(targets);
			case BookkeepingPackage.QUEUED_DELETE__OBJECTS:
				return OBJECTS_EDEFAULT == null ? objects != null : !OBJECTS_EDEFAULT.equals(objects);
			case BookkeepingPackage.QUEUED_DELETE__COMMITTED:
				return committed != COMMITTED_EDEFAULT;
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
		result.append(" (uri: ");
		result.append(uri);
		result.append(", partitionId: ");
		result.append(partitionId);
		result.append(", modelId: ");
		result.append(modelId);
		result.append(", token: ");
		result.append(token);
		result.append(", checked: ");
		result.append(checked);
		result.append(", targets: ");
		result.append(targets);
		result.append(", objects: ");
		result.append(objects);
		result.append(", committed: ");
		result.append(committed);
		result.append(')');
		return result.toString();
	}

} // QueuedDelete
